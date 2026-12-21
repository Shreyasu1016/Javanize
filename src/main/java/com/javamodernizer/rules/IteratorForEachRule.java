package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.UnknownType;
import com.github.javaparser.ast.type.VarType;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Rule 7 - manual iterator loops become enhanced for-each loops, or
 * {@code collection.removeIf(...)} when the loop only removes matching elements.
 */
public class IteratorForEachRule implements Rule {

    @Override
    public String id() {
        return "iterator-for-each";
    }

    @Override
    public String name() {
        return "Iterator loop → for-each / removeIf";
    }

    @Override
    public int order() {
        return 60;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Replaces manual Iterator while/for loops with enhanced for-each loops, or removeIf(...) for pure removal loops.";
    }

    @Override
    public void apply(RuleContext context) {
        // Process in reverse document order so nested loops are handled first
        List<Statement> statements = new ArrayList<>(context.compilationUnit().findAll(Statement.class));
        for (int i = statements.size() - 1; i >= 0; i--) {
            Statement st = statements.get(i);
            if (st instanceof WhileStmt whileStmt) {
                tryWhile(context, whileStmt);
            } else if (st instanceof ForStmt forStmt) {
                tryFor(context, forStmt);
            }
        }
    }

    // ------------------------------------------------------------------
    // while (it.hasNext()) { ... } with "Iterator<T> it = coll.iterator();" before it
    // ------------------------------------------------------------------

    private void tryWhile(RuleContext context, WhileStmt loop) {
        if (!isHasNext(loop.getCondition()).isPresent()) {
            return;
        }
        String itName = isHasNext(loop.getCondition()).get();
        if (!(loop.getParentNode().orElse(null) instanceof BlockStmt parent)) {
            return;
        }
        int index = parent.getStatements().indexOf(loop);
        if (index <= 0) {
            return;
        }
        Statement previous = parent.getStatement(index - 1);
        IteratorDecl decl = parseIteratorDeclaration(previous, itName);
        if (decl == null) {
            return;
        }
        // The iterator variable must not be used after the loop
        for (int i = index + 1; i < parent.getStatements().size(); i++) {
            if (references(parent.getStatement(i), itName)) {
                context.warn(loop, "Iterator '" + itName + "' is used after the loop; left unchanged.");
                return;
            }
        }
        Statement replacement = buildReplacement(context, loop, loop.getBody(), itName, decl.collectionExpr(), true);
        if (replacement == null) {
            return;
        }
        AstUtils.replace(loop, replacement);
        previous.remove();
    }

    // ------------------------------------------------------------------
    // for (Iterator<T> it = coll.iterator(); it.hasNext();) { ... }
    // ------------------------------------------------------------------

    private void tryFor(RuleContext context, ForStmt loop) {
        if (!loop.getUpdate().isEmpty() || loop.getCompare().isEmpty() || loop.getInitialization().size() != 1) {
            return;
        }
        Optional<String> itNameOpt = isHasNext(loop.getCompare().get());
        if (itNameOpt.isEmpty()) {
            return;
        }
        String itName = itNameOpt.get();
        if (!(loop.getInitialization().get(0) instanceof VariableDeclarationExpr init) || init.getVariables().size() != 1) {
            return;
        }
        IteratorDecl decl = parseIteratorDeclaration(init, itName);
        if (decl == null) {
            return;
        }
        Statement replacement = buildReplacement(context, loop, loop.getBody(), itName, decl.collectionExpr(), false);
        if (replacement == null) {
            return;
        }
        AstUtils.replace(loop, replacement);
    }

    private record IteratorDecl(Expression collectionExpr) {
    }

    private IteratorDecl parseIteratorDeclaration(Statement statement, String itName) {
        if (statement instanceof ExpressionStmt es && es.getExpression() instanceof VariableDeclarationExpr vde) {
            return parseIteratorDeclaration(vde, itName);
        }
        return null;
    }

    private IteratorDecl parseIteratorDeclaration(VariableDeclarationExpr vde, String itName) {
        if (vde.getVariables().size() != 1) {
            return null;
        }
        VariableDeclarator declarator = vde.getVariable(0);
        if (!declarator.getNameAsString().equals(itName) || declarator.getInitializer().isEmpty()) {
            return null;
        }
        boolean iteratorType = declarator.getType().isVarType()
                || (declarator.getType() instanceof ClassOrInterfaceType cit
                && (AstUtils.dottedName(cit).equals("Iterator") || AstUtils.dottedName(cit).equals("java.util.Iterator")));
        if (!iteratorType) {
            return null;
        }
        if (!(declarator.getInitializer().get() instanceof MethodCallExpr call)
                || !call.getNameAsString().equals("iterator") || !call.getArguments().isEmpty()
                || call.getScope().isEmpty()) {
            return null;
        }
        // Keep the original scope node (not a clone): it stays attached to the AST so
        // variable type resolution can verify that the collection supports removeIf.
        return new IteratorDecl(call.getScope().get());
    }

    private Optional<String> isHasNext(Expression condition) {
        if (condition instanceof MethodCallExpr call && call.getNameAsString().equals("hasNext")
                && call.getArguments().isEmpty() && call.getTypeArguments().isEmpty()
                && call.getScope().orElse(null) instanceof NameExpr scope) {
            return Optional.of(scope.getNameAsString());
        }
        return Optional.empty();
    }

    /**
     * Builds the replacement statement for the loop body, or returns null (after
     * reporting a warning) when the pattern is not provably safe.
     */
    private Statement buildReplacement(RuleContext context, Statement loop, Statement body, String itName,
                                       Expression collectionExpr, boolean iteratorDeclaredBeforeLoop) {
        BlockStmt bodyBlock = body instanceof BlockStmt b ? b : new BlockStmt(new NodeList<>(body));
        if (bodyBlock.getStatements().isEmpty()) {
            context.warn(loop, "Iterator loop does not start with 'next()'; left unchanged.");
            return null;
        }
        Statement first = bodyBlock.getStatement(0);
        if (!(first instanceof ExpressionStmt firstExpr) || !(firstExpr.getExpression() instanceof VariableDeclarationExpr nextDecl)
                || nextDecl.getVariables().size() != 1) {
            return null; // not the recognized "T v = it.next();" shape
        }
        VariableDeclarator elementVar = nextDecl.getVariable(0);
        if (elementVar.getInitializer().isEmpty() || !isNextCall(elementVar.getInitializer().get(), itName)) {
            return null;
        }
        Type elementType = elementVar.getType();
        if (elementType.isVarType() && context.targetVersion() < 10) {
            context.warn(loop, "Iterator loop uses 'var' for the element, which requires Java 10+; left unchanged.");
            return null;
        }
        if (elementType.isUnknownType()) {
            return null;
        }
        String varName = elementVar.getNameAsString();
        List<Statement> rest = new ArrayList<>();
        for (int i = 1; i < bodyBlock.getStatements().size(); i++) {
            rest.add(bodyBlock.getStatement(i));
        }

        boolean anyUse = rest.stream().anyMatch(st -> references(st, itName));
        if (anyUse) {
            // Only the "if (cond) { it.remove(); }" shape can become removeIf
            if (rest.size() == 1 && rest.get(0) instanceof IfStmt ifStmt) {
                Expression predicate = removeIfCondition(ifStmt, itName);
                if (predicate == null) {
                    context.warn(loop, "Iterator '" + itName + "' is used in ways other than next()/remove(); loop left unchanged.");
                    return null;
                }
                if (hasSideEffectsOrUnsafeCaptures(predicate, varName, loop)) {
                    context.warn(loop, "removeIf condition assigns variables or captures non-effectively-final locals; loop left unchanged.");
                    return null;
                }
                if (!isCollectionExpression(collectionExpr)) {
                    context.warn(loop, "Cannot verify that '" + collectionExpr + "' supports removeIf(...); loop left unchanged.");
                    return null;
                }
                String lambdaText;
                if (elementType.isVarType() || elementType.isUnknownType()) {
                    lambdaText = varName + " -> " + RuleSupport.source(predicate);
                } else {
                    lambdaText = "(" + elementType.clone().toString() + " " + varName + ") -> " + RuleSupport.source(predicate);
                }
                Optional<Expression> removeIfExpr = RuleSupport.parseExpression(
                        RuleSupport.source(collectionExpr) + ".removeIf(" + lambdaText + ")");
                if (removeIfExpr.isEmpty()) {
                    context.warn(loop, "Could not construct removeIf(...) for the iterator removal loop; left unchanged.");
                    return null;
                }
                context.change(loop, "Replaced iterator removal loop with removeIf(...)");
                return new ExpressionStmt(removeIfExpr.get());
            }
            context.warn(loop, "Iterator '" + itName + "' is used in ways other than next()/remove(); loop left unchanged.");
            return null;
        }

        // Plain for-each conversion
        NodeList<Statement> newBody = new NodeList<>();
        for (Statement st : rest) {
            newBody.add(st.clone());
        }
        ForEachStmt forEach = new ForEachStmt();
        forEach.setVariable(new VariableDeclarationExpr(new VariableDeclarator(elementType.clone(), varName)));
        forEach.setIterable(collectionExpr.clone());
        forEach.setBody(new BlockStmt(newBody));
        context.change(loop, "Replaced manual iterator loop with enhanced for-each ('" + varName + "')");
        return forEach;
    }

    private boolean isNextCall(Expression expression, String itName) {
        return expression instanceof MethodCallExpr call && call.getNameAsString().equals("next")
                && call.getArguments().isEmpty() && call.getTypeArguments().isEmpty()
                && call.getScope().orElse(null) instanceof NameExpr scope && scope.getNameAsString().equals(itName);
    }

    /** Returns the condition when {@code if (cond) it.remove();} matches, otherwise null. */
    private Expression removeIfCondition(IfStmt ifStmt, String itName) {
        if (ifStmt.getElseStmt().isPresent()) {
            return null;
        }
        if (references(ifStmt.getCondition(), itName)) {
            return null;
        }
        Statement thenStmt = ifStmt.getThenStmt();
        Expression removed = null;
        if (thenStmt instanceof ExpressionStmt es) {
            removed = es.getExpression();
        } else if (thenStmt instanceof BlockStmt block && block.getStatements().size() == 1
                && block.getStatement(0) instanceof ExpressionStmt es) {
            removed = es.getExpression();
        }
        if (removed instanceof MethodCallExpr call && call.getNameAsString().equals("remove")
                && call.getArguments().isEmpty() && call.getTypeArguments().isEmpty()
                && call.getScope().orElse(null) instanceof NameExpr scope && scope.getNameAsString().equals(itName)) {
            return ifStmt.getCondition();
        }
        return null;
    }

    private boolean hasSideEffectsOrUnsafeCaptures(Expression predicate, String lambdaParam, Statement loop) {
        for (AssignExpr assign : predicate.findAll(AssignExpr.class)) {
            if (assign.getTarget() instanceof NameExpr ne && !ne.getNameAsString().equals(lambdaParam)) {
                return true;
            }
        }
        for (UnaryExpr unary : predicate.findAll(UnaryExpr.class)) {
            if (unary.getExpression() instanceof NameExpr ne && !ne.getNameAsString().equals(lambdaParam)
                    && (unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT)) {
                return true;
            }
        }
        // Captured locals must be effectively final: any variable assigned in the enclosing method blocks the rewrite
        Node scope = loop.findAncestor(MethodDeclaration.class).map(m -> (Node) m).orElse(null);
        if (scope == null) {
            scope = loop.getParentNode().orElse(null);
        }
        if (scope == null) {
            return true;
        }
        Set<String> assigned = new HashSet<>();
        for (AssignExpr assign : scope.findAll(AssignExpr.class)) {
            if (assign.getTarget() instanceof NameExpr ne) {
                assigned.add(ne.getNameAsString());
            }
        }
        for (UnaryExpr unary : scope.findAll(UnaryExpr.class)) {
            if (unary.getExpression() instanceof NameExpr ne
                    && (unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT)) {
                assigned.add(ne.getNameAsString());
            }
        }
        for (NameExpr ne : predicate.findAll(NameExpr.class)) {
            if (!ne.getNameAsString().equals(lambdaParam) && assigned.contains(ne.getNameAsString())) {
                return true;
            }
        }
        return false;
    }

    private boolean isCollectionExpression(Expression expression) {
        if (expression instanceof NameExpr ne) {
            return AstUtils.resolveVariableType(expression, ne.getNameAsString())
                    .map(AstUtils::isKnownCollectionOrIterable).orElse(false);
        }
        if (expression instanceof MethodCallExpr call) {
            String name = call.getNameAsString();
            return name.equals("keySet") || name.equals("values") || name.equals("entrySet") || name.equals("subList");
        }
        return false;
    }

    private boolean references(Node node, String name) {
        return node.findAll(NameExpr.class).stream().anyMatch(ne -> ne.getNameAsString().equals(name));
    }
}
