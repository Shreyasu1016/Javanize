package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ContinueStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.WildcardType;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Rule 14 - enhanced for loops that build a result list by filtering and/or
 * transforming elements become stream pipelines ending in
 * {@code collect(Collectors.toList())}.
 * <p>
 * Only the recognizable shape is rewritten:
 * <pre>
 * List&lt;R&gt; result = new ArrayList&lt;&gt;();
 * for (T x : source) {
 *     if (cond) {            // optional, or "if (!cond) continue;"
 *         result.add(expr);
 *     }
 * }
 * </pre>
 * The source must be a collection with a known element type, the result must be
 * declared as {@code List}, {@code Collection} or {@code Iterable}, and every
 * captured local must be effectively final so the lambda compiles.
 */
public class StreamPipelineRule implements Rule {

    private static final Set<String> RESULT_TYPES = Set.of(
            "List", "Collection", "Iterable", "java.util.List", "java.util.Collection", "java.lang.Iterable");

    private static final Set<String> SOURCE_MUTATORS = Set.of(
            "add", "addAll", "remove", "removeAll", "retainAll", "clear", "set", "sort", "replaceAll", "removeIf");

    @Override
    public String id() {
        return "stream-pipeline";
    }

    @Override
    public String name() {
        return "Filter/map/collect → Stream API";
    }

    @Override
    public int order() {
        return 80;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Rewrites loops that filter and/or transform elements into a collection into stream pipelines with filter, map and collect(Collectors.toList()).";
    }

    @Override
    public void apply(RuleContext context) {
        List<ForEachStmt> loops = new ArrayList<>(context.compilationUnit().findAll(ForEachStmt.class));
        for (int i = loops.size() - 1; i >= 0; i--) {
            tryConvert(context, loops.get(i));
        }
    }

    /** A parsed loop body: optional filter condition plus the value added to the result. */
    private record BodyPlan(Expression condition, Expression value) {
    }

    private void tryConvert(RuleContext context, ForEachStmt loop) {
        if (!(loop.getParentNode().orElse(null) instanceof BlockStmt parent)) {
            return;
        }
        int loopIndex = parent.getStatements().indexOf(loop);
        if (loopIndex <= 0) {
            return;
        }
        Statement previous = parent.getStatement(loopIndex - 1);
        if (!(previous instanceof ExpressionStmt prevStmt) || !(prevStmt.getExpression() instanceof VariableDeclarationExpr vde)) {
            return;
        }
        if (vde.getVariables().size() != 1) {
            return;
        }
        VariableDeclarator resultDeclarator = vde.getVariable(0);
        if (!(resultDeclarator.getType() instanceof ClassOrInterfaceType resultType)
                || !RESULT_TYPES.contains(AstUtils.dottedName(resultType))) {
            return;
        }
        if (resultType.getTypeArguments().isEmpty() || resultType.getTypeArguments().get().size() != 1
                || resultType.getTypeArguments().get().get(0) instanceof WildcardType) {
            return;
        }
        if (resultDeclarator.getInitializer().isEmpty()
                || !(resultDeclarator.getInitializer().get() instanceof ObjectCreationExpr creation)
                || creation.getAnonymousClassBody().isPresent()
                || !creation.getArguments().isEmpty()) {
            return;
        }
        if (!(creation.getType() instanceof ClassOrInterfaceType createdType)) {
            return;
        }
        String createdName = AstUtils.dottedName(createdType);
        boolean emptyContainer = (createdName.equals("ArrayList") || createdName.equals("java.util.ArrayList")
                || createdName.equals("LinkedList") || createdName.equals("java.util.LinkedList"))
                && (createdType.getTypeArguments().isEmpty() || createdType.getTypeArguments().get().isEmpty()
                || createdType.getTypeArguments().get().size() == 1);
        if (!emptyContainer) {
            return;
        }
        String resultName = resultDeclarator.getNameAsString();

        // Loop variable
        VariableDeclarationExpr loopVariable = loop.getVariable();
        if (loopVariable.getVariables().size() != 1 || !loopVariable.getAnnotations().isEmpty()) {
            return;
        }
        VariableDeclarator elementDeclarator = loopVariable.getVariable(0);
        String elementName = elementDeclarator.getNameAsString();
        Type elementType = elementDeclarator.getType();
        if (elementType.isUnknownType() || !elementType.getAnnotations().isEmpty()) {
            return;
        }

        // Source collection
        Expression iterable = loop.getIterable();
        String sourceName;
        if (iterable instanceof NameExpr ne) {
            sourceName = ne.getNameAsString();
        } else if (iterable instanceof FieldAccessExpr fa) {
            sourceName = fa.getNameAsString();
        } else {
            return;
        }
        if (sourceName.equals(resultName) || sourceName.equals(elementName)) {
            return;
        }
        Optional<Type> sourceTypeOpt = AstUtils.resolveVariableType(loop, sourceName);
        if (sourceTypeOpt.isEmpty() || !(sourceTypeOpt.get() instanceof ClassOrInterfaceType sourceType)
                || !AstUtils.isKnownCollectionOrIterable(sourceType)) {
            return;
        }
        if (sourceType.getTypeArguments().isEmpty() || sourceType.getTypeArguments().get().size() != 1
                || sourceType.getTypeArguments().get().get(0) instanceof WildcardType) {
            return;
        }
        Type sourceElementType = sourceType.getTypeArguments().get().get(0);
        if (!elementType.isVarType() && !AstUtils.sameTypeText(elementType, sourceElementType)) {
            return; // loop variable is widened or narrowed: lambda inference could change overload resolution
        }

        BodyPlan plan = parseBody(loop.getBody(), resultName, elementName);
        if (plan == null) {
            return;
        }
        boolean identityMap = plan.value() instanceof NameExpr ne && ne.getNameAsString().equals(elementName);
        if (plan.condition() == null && identityMap) {
            return; // plain copy loop: a stream pipeline would be pure noise
        }
        if (references(plan.value(), resultName) || (plan.condition() != null && references(plan.condition(), resultName))) {
            return;
        }
        if (isReassigned(plan.value(), elementName) || (plan.condition() != null && isReassigned(plan.condition(), elementName))) {
            context.warn(loop, "Loop variable '" + elementName + "' is reassigned in the loop body; left unchanged.");
            return;
        }
        if (modifiesName(plan.value(), sourceName) || (plan.condition() != null && modifiesName(plan.condition(), sourceName))) {
            context.warn(loop, "The loop modifies the source collection '" + sourceName + "' while iterating; left unchanged.");
            return;
        }
        String nonFinal = nonEffectivelyFinalCapture(loop, plan, elementName);
        if (nonFinal != null) {
            context.warn(loop, "Loop body captures '" + nonFinal + "', which is reassigned in the enclosing method; a lambda would not compile, left unchanged.");
            return;
        }

        String collectors = RuleSupport.ensureImport(context.compilationUnit(), "java.util.stream.Collectors");
        // Explicit parameter types avoid a JavaParser LPP quirk that inserts a space
        // before untyped lambda parameters, and are valid for Predicate/Function.
        String lambdaPrefix = "(" + sourceElementType.clone().toString() + " " + elementName + ") -> ";
        StringBuilder text = new StringBuilder(RuleSupport.source(iterable)).append(".stream()");
        if (plan.condition() != null) {
            text.append(".filter(").append(lambdaPrefix).append(RuleSupport.source(plan.condition())).append(')');
        }
        if (!identityMap) {
            text.append(".map(").append(lambdaPrefix).append(RuleSupport.source(plan.value())).append(')');
        }
        text.append(".collect(").append(collectors).append(".toList())");

        Optional<Expression> parsed = RuleSupport.parseExpression(text.toString());
        if (parsed.isEmpty()) {
            return;
        }
        int line = RuleContext.lineOf(loop);
        resultDeclarator.setInitializer(parsed.get());
        loop.remove();
        context.changeAtLine(line, "Replaced filter/map accumulation loop over '" + sourceName
                + "' with a stream pipeline collecting into '" + resultName + "'");
    }

    private BodyPlan parseBody(Statement body, String resultName, String elementName) {
        List<Statement> statements = statementsOf(body);
        if (statements == null || statements.isEmpty()) {
            return null;
        }
        // Shape 1: result.add(expr);
        if (statements.size() == 1 && !(statements.get(0) instanceof IfStmt)) {
            Expression added = addArgument(statements.get(0), resultName);
            return added == null ? null : new BodyPlan(null, added);
        }
        // Shape 2: if (cond) { result.add(expr); }  or  if (cond) result.add(expr);
        if (statements.size() == 1 && statements.get(0) instanceof IfStmt ifStmt && ifStmt.getElseStmt().isEmpty()) {
            List<Statement> thenStatements = statementsOf(ifStmt.getThenStmt());
            if (thenStatements == null || thenStatements.size() != 1) {
                return null;
            }
            Expression added = addArgument(thenStatements.get(0), resultName);
            return added == null ? null : new BodyPlan(ifStmt.getCondition(), added);
        }
        // Shape 3: if (cond) continue; result.add(expr);
        if (statements.size() == 2 && statements.get(0) instanceof IfStmt guard && guard.getElseStmt().isEmpty()
                && isContinueOnly(guard.getThenStmt())) {
            Expression added = addArgument(statements.get(1), resultName);
            if (added == null) {
                return null;
            }
            Optional<Expression> negated = RuleSupport.parseExpression("!(" + RuleSupport.source(guard.getCondition()) + ")");
            return negated.map(expr -> new BodyPlan(expr, added)).orElse(null);
        }
        return null;
    }

    private List<Statement> statementsOf(Statement statement) {
        if (statement instanceof BlockStmt block) {
            return block.getStatements();
        }
        return List.of(statement);
    }

    private boolean isContinueOnly(Statement statement) {
        List<Statement> statements = statementsOf(statement);
        return statements.size() == 1 && statements.get(0) instanceof ContinueStmt cs && cs.getLabel().isEmpty();
    }

    /** Returns the argument when {@code statement} is {@code resultName.add(arg);}, else null. */
    private Expression addArgument(Statement statement, String resultName) {
        if (!(statement instanceof ExpressionStmt es) || !(es.getExpression() instanceof MethodCallExpr call)) {
            return null;
        }
        if (!call.getNameAsString().equals("add") || call.getArguments().size() != 1
                || call.getTypeArguments().isPresent()) {
            return null;
        }
        if (!(call.getScope().orElse(null) instanceof NameExpr scope) || !scope.getNameAsString().equals(resultName)) {
            return null;
        }
        return call.getArgument(0);
    }

    private boolean references(Node node, String name) {
        return node.findAll(NameExpr.class).stream().anyMatch(ne -> ne.getNameAsString().equals(name));
    }

    private boolean isReassigned(Node node, String name) {
        for (AssignExpr assign : node.findAll(AssignExpr.class)) {
            if (assign.getTarget() instanceof NameExpr ne && ne.getNameAsString().equals(name)) {
                return true;
            }
        }
        for (UnaryExpr unary : node.findAll(UnaryExpr.class)) {
            if (unary.getExpression() instanceof NameExpr ne && ne.getNameAsString().equals(name)
                    && (unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT)) {
                return true;
            }
        }
        return false;
    }

    private boolean modifiesName(Expression expression, String name) {
        for (MethodCallExpr call : expression.findAll(MethodCallExpr.class)) {
            if (call.getScope().orElse(null) instanceof NameExpr scope && scope.getNameAsString().equals(name)
                    && SOURCE_MUTATORS.contains(call.getNameAsString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the name of a local variable that is referenced by the lambda body
     * and reassigned somewhere in the enclosing method, or null when all captured
     * variables are effectively final.
     */
    private String nonEffectivelyFinalCapture(ForEachStmt loop, BodyPlan plan, String elementName) {
        Node scope = loop.findAncestor(MethodDeclaration.class).map(m -> (Node) m).orElse(null);
        if (scope == null) {
            scope = loop.getParentNode().orElse(null);
        }
        if (scope == null) {
            return null;
        }
        Set<String> assigned = new HashSet<>();
        for (AssignExpr assign : scope.findAll(AssignExpr.class)) {
            collectTargetNames(assign.getTarget(), assigned);
        }
        for (UnaryExpr unary : scope.findAll(UnaryExpr.class)) {
            if (unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT) {
                collectTargetNames(unary.getExpression(), assigned);
            }
        }
        if (assigned.isEmpty()) {
            return null;
        }
        Set<String> referenced = new HashSet<>();
        collectReferenced(plan.value(), referenced);
        if (plan.condition() != null) {
            collectReferenced(plan.condition(), referenced);
        }
        referenced.remove(elementName);
        for (String name : referenced) {
            if (assigned.contains(name)) {
                return name;
            }
        }
        return null;
    }

    private void collectTargetNames(Expression target, Set<String> names) {
        if (target instanceof NameExpr ne) {
            names.add(ne.getNameAsString());
        } else if (target instanceof EnclosedExpr enclosed) {
            collectTargetNames(enclosed.getInner(), names);
        }
    }

    private void collectReferenced(Expression expression, Set<String> names) {
        if (expression instanceof NameExpr ne) {
            names.add(ne.getNameAsString());
        }
        for (NameExpr ne : expression.findAll(NameExpr.class)) {
            names.add(ne.getNameAsString());
        }
    }
}
