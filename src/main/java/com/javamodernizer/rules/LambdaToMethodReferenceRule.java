package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.TypeExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.WildcardType;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rule 2 - lambdas whose body only forwards their parameters to a single method or
 * constructor call become method references.
 */
public class LambdaToMethodReferenceRule implements Rule {

    @Override
    public String id() {
        return "lambda-to-method-reference";
    }

    @Override
    public String name() {
        return "Lambda → method reference";
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Rewrites lambdas that only forward their parameters to one method or constructor as method references.";
    }

    @Override
    public void apply(RuleContext context) {
        List<LambdaExpr> lambdas = new ArrayList<>(context.compilationUnit().findAll(LambdaExpr.class));
        for (int i = lambdas.size() - 1; i >= 0; i--) {
            tryConvert(context, lambdas.get(i));
        }
    }

    private void tryConvert(RuleContext context, LambdaExpr lambda) {
        Optional<Expression> body = simpleBody(lambda);
        if (body.isEmpty()) {
            return;
        }
        for (Parameter p : lambda.getParameters()) {
            if (p.isVarArgs()) {
                return;
            }
        }
        Expression expr = body.get();
        if (expr instanceof MethodCallExpr call) {
            tryConvertCall(context, lambda, call);
        } else if (expr instanceof ObjectCreationExpr creation) {
            tryConvertConstructor(context, lambda, creation);
        }
    }

    /** Expression body, or a block containing a single return / expression statement. */
    private Optional<Expression> simpleBody(LambdaExpr lambda) {
        Statement statement = lambda.getBody();
        if (statement instanceof ExpressionStmt es) {
            return Optional.of(es.getExpression());
        }
        if (statement instanceof BlockStmt block && block.getStatements().size() == 1) {
            Statement only = block.getStatement(0);
            if (only instanceof ReturnStmt rs && rs.getExpression().isPresent()) {
                return rs.getExpression();
            }
            if (only instanceof ExpressionStmt es) {
                return Optional.of(es.getExpression());
            }
        }
        return Optional.empty();
    }

    private record FunctionalShape(int typeArgCount, int paramCount) {
    }

    /** Well-known generic functional interfaces: number of type arguments and SAM parameters. */
    private static final Map<String, FunctionalShape> FUNCTIONAL_SHAPES = Map.ofEntries(
            Map.entry("Function", new FunctionalShape(2, 1)),
            Map.entry("BiFunction", new FunctionalShape(3, 2)),
            Map.entry("UnaryOperator", new FunctionalShape(1, 1)),
            Map.entry("BinaryOperator", new FunctionalShape(1, 2)),
            Map.entry("Predicate", new FunctionalShape(1, 1)),
            Map.entry("BiPredicate", new FunctionalShape(2, 2)),
            Map.entry("Consumer", new FunctionalShape(1, 1)),
            Map.entry("BiConsumer", new FunctionalShape(2, 2)),
            Map.entry("Comparator", new FunctionalShape(1, 2)),
            Map.entry("Comparable", new FunctionalShape(1, 1)));

    private void tryConvertCall(RuleContext context, LambdaExpr lambda, MethodCallExpr call) {
        if (call.getTypeArguments().isPresent()) {
            return;
        }
        Expression scope = call.getScope().orElse(null);
        if (scope instanceof NameExpr receiver && isLambdaParameter(lambda, receiver.getNameAsString())) {
            // x -> x.method(...) becomes Type::method when the receiver's type is known
            tryUnboundInstanceReference(context, lambda, call, receiver);
            return;
        }
        if (!forwardsParameters(lambda, call.getArguments())) {
            return;
        }
        MethodReferenceExpr reference = new MethodReferenceExpr();
        reference.setIdentifier(call.getNameAsString());

        if (scope == null) {
            // Unqualified call: foo(args) -> this::foo or EnclosingType::foo for static methods
            if (!resolveUnqualifiedScope(lambda, call, reference, context)) {
                return;
            }
        } else if (scope instanceof ThisExpr || scope instanceof SuperExpr || scope instanceof ClassExpr) {
            reference.setScope(scope.clone());
        } else if (scope instanceof NameExpr nameExpr) {
            if (!resolveNameScope(lambda, call, nameExpr, reference, context)) {
                return;
            }
        } else if (scope instanceof FieldAccessExpr fieldAccess) {
            if (!isStableReceiver(fieldAccess)) {
                context.warn(lambda, "Lambda receiver '" + fieldAccess + "' is not a final field; a method reference would capture it earlier, left unchanged.");
                return;
            }
            reference.setScope(fieldAccess.clone());
        } else {
            // Chained call / new expression as receiver: skip silently unless it is a simple instance call
            return;
        }
        AstUtils.replace(lambda, reference);
        context.change(lambda, "Replaced lambda with method reference " + reference);
    }

    /**
     * Converts {@code x -> x.method(rest...)} (where the remaining arguments are
     * the other lambda parameters in order) into the unbound instance method
     * reference {@code Type::method}. The receiver type comes from an explicit
     * lambda parameter type or from the generic functional interface that is the
     * lambda's target type.
     */
    private void tryUnboundInstanceReference(RuleContext context, LambdaExpr lambda, MethodCallExpr call, NameExpr receiver) {
        NodeList<Parameter> params = lambda.getParameters();
        if (params.isEmpty() || !params.get(0).getNameAsString().equals(receiver.getNameAsString())) {
            return;
        }
        if (call.getArguments().size() != params.size() - 1) {
            return;
        }
        for (int i = 1; i < params.size(); i++) {
            if (!(call.getArguments().get(i - 1) instanceof NameExpr arg)
                    || !arg.getNameAsString().equals(params.get(i).getNameAsString())) {
                return;
            }
        }
        Optional<Type> receiverType = lambdaParameterType(lambda, 0);
        if (receiverType.isEmpty() || !(receiverType.get() instanceof ClassOrInterfaceType cit)) {
            return;
        }
        if (isTypeVariableLike(cit, lambda) || containsWildcard(cit)) {
            return;
        }
        ClassOrInterfaceType scopeType = cit.clone();
        scopeType.setAnnotations(new NodeList<>());
        MethodReferenceExpr reference = new MethodReferenceExpr();
        reference.setScope(new TypeExpr(scopeType));
        reference.setIdentifier(call.getNameAsString());
        AstUtils.replace(lambda, reference);
        context.change(lambda, "Replaced lambda with method reference " + reference);
    }

    private boolean isLambdaParameter(LambdaExpr lambda, String name) {
        return lambda.getParameters().stream().anyMatch(p -> p.getNameAsString().equals(name));
    }

    /** Type of the lambda parameter at {@code index}: explicit when written, otherwise from the target functional interface. */
    private Optional<Type> lambdaParameterType(LambdaExpr lambda, int index) {
        if (index >= lambda.getParameters().size()) {
            return Optional.empty();
        }
        Parameter parameter = lambda.getParameter(index);
        if (!parameter.getType().isUnknownType() && !parameter.getType().isVarType()) {
            return Optional.of(parameter.getType());
        }
        Optional<ClassOrInterfaceType> target = lambdaTargetType(lambda);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        ClassOrInterfaceType functionalInterface = target.get();
        FunctionalShape shape = FUNCTIONAL_SHAPES.get(functionalInterface.getNameAsString());
        if (shape == null || index >= shape.paramCount()) {
            return Optional.empty();
        }
        NodeList<Type> typeArguments = functionalInterface.getTypeArguments().orElse(new NodeList<>());
        if (typeArguments.size() != shape.typeArgCount()) {
            return Optional.empty();
        }
        return Optional.of(shape.typeArgCount() == 1 ? typeArguments.get(0) : typeArguments.get(index));
    }

    private Optional<ClassOrInterfaceType> lambdaTargetType(LambdaExpr lambda) {
        Node parent = lambda.getParentNode().orElse(null);
        if (parent instanceof VariableDeclarator declarator && declarator.getInitializer().orElse(null) == lambda
                && declarator.getType() instanceof ClassOrInterfaceType cit) {
            return Optional.of(cit);
        }
        if (parent instanceof CastExpr cast && cast.getExpression() == lambda
                && cast.getType() instanceof ClassOrInterfaceType cit) {
            return Optional.of(cit);
        }
        if (parent instanceof AssignExpr assign && assign.getValue() == lambda) {
            String name = null;
            if (assign.getTarget() instanceof NameExpr ne) {
                name = ne.getNameAsString();
            } else if (assign.getTarget() instanceof FieldAccessExpr fa) {
                name = fa.getNameAsString();
            }
            if (name != null) {
                Optional<Type> type = AstUtils.resolveVariableType(assign, name);
                if (type.isPresent() && type.get() instanceof ClassOrInterfaceType cit) {
                    return Optional.of(cit);
                }
            }
        }
        return Optional.empty();
    }

    private boolean isTypeVariableLike(ClassOrInterfaceType type, LambdaExpr lambda) {
        String name = type.getNameAsString();
        if (name.length() == 1 && Character.isUpperCase(name.charAt(0))) {
            return true;
        }
        Node current = lambda.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof com.github.javaparser.ast.body.ClassOrInterfaceDeclaration cid
                    && cid.getTypeParameters().stream().anyMatch(tp -> tp.getNameAsString().equals(name))) {
                return true;
            }
            if (current instanceof MethodDeclaration md
                    && md.getTypeParameters().stream().anyMatch(tp -> tp.getNameAsString().equals(name))) {
                return true;
            }
            current = current.getParentNode().orElse(null);
        }
        return false;
    }

    private boolean containsWildcard(ClassOrInterfaceType type) {
        return type.getTypeArguments().map(args -> args.stream().anyMatch(t -> t instanceof WildcardType)).orElse(false);
    }

    private boolean resolveUnqualifiedScope(LambdaExpr lambda, MethodCallExpr call, MethodReferenceExpr reference, RuleContext context) {
        MethodDeclaration enclosingMethod = lambda.findAncestor(MethodDeclaration.class).orElse(null);
        TypeDeclaration<?> enclosingType = lambda.findAncestor(TypeDeclaration.class).orElse(null);
        String name = call.getNameAsString();
        int argc = call.getArguments().size();
        List<MethodDeclaration> matching = new ArrayList<>();
        if (enclosingType != null) {
            for (MethodDeclaration m : enclosingType.getMethods()) {
                if (m.getNameAsString().equals(name) && m.getParameters().size() == argc) {
                    matching.add(m);
                }
            }
        }
        boolean hasStatic = matching.stream().anyMatch(MethodDeclaration::isStatic);
        boolean hasInstance = matching.stream().anyMatch(m -> !m.isStatic());
        if (hasStatic && !hasInstance && enclosingType != null) {
            reference.setScope(new NameExpr(enclosingType.getNameAsString()));
            return true;
        }
        if (hasInstance && !hasStatic && enclosingMethod != null && !enclosingMethod.isStatic()) {
            reference.setScope(new ThisExpr());
            return true;
        }
        if (matching.isEmpty() && enclosingMethod != null && !enclosingMethod.isStatic() && !insideAnonymousOrLocalClass(lambda)) {
            reference.setScope(new ThisExpr());
            return true;
        }
        context.warn(lambda, "Cannot resolve the receiver of '" + name + "' for a method reference; lambda left unchanged.");
        return false;
    }

    private boolean insideAnonymousOrLocalClass(Node node) {
        Node current = node.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof ObjectCreationExpr oce && oce.getAnonymousClassBody().isPresent()) {
                return true;
            }
            if (current instanceof com.github.javaparser.ast.stmt.LocalClassDeclarationStmt
                    || current instanceof com.github.javaparser.ast.stmt.LocalRecordDeclarationStmt) {
                return true;
            }
            current = current.getParentNode().orElse(null);
        }
        return false;
    }

    private boolean resolveNameScope(LambdaExpr lambda, MethodCallExpr call, NameExpr nameExpr,
                                     MethodReferenceExpr reference, RuleContext context) {
        String name = nameExpr.getNameAsString();
        Optional<Type> variableType = AstUtils.resolveVariableType(call, name);
        if (variableType.isPresent()) {
            // A variable (local, parameter or field)
            if (isEffectivelyFinalVariable(call, name)) {
                reference.setScope(nameExpr.clone());
                return true;
            }
            context.warn(lambda, "Lambda receiver '" + name + "' is not effectively final; a method reference would capture it earlier, left unchanged.");
            return false;
        }
        // Not a variable in this file: treat capitalized names as type names (static method reference)
        if (!name.isEmpty() && Character.isUpperCase(name.charAt(0))) {
            reference.setScope(new TypeExpr(new ClassOrInterfaceType(null, name)));
            return true;
        }
        context.warn(lambda, "Cannot verify that '" + name + "' is an effectively final receiver or a type; lambda left unchanged.");
        return false;
    }

    /** True when {@code name} refers to a final field or an effectively-final local/parameter. */
    private boolean isEffectivelyFinalVariable(Node from, String name) {
        // Find declaration
        Node current = from;
        Node child = from;
        while (current != null) {
            if (current instanceof com.github.javaparser.ast.stmt.BlockStmt block) {
                for (Statement st : block.getStatements()) {
                    if (st == child) {
                        break;
                    }
                    VariableDeclarator decl = localDeclarator(st, name);
                    if (decl != null) {
                        return !isReassigned(from, name, block);
                    }
                }
            } else if (current instanceof com.github.javaparser.ast.body.MethodDeclaration md) {
                for (Parameter p : md.getParameters()) {
                    if (p.getNameAsString().equals(name)) {
                        return !isReassigned(from, name, md.getBody().orElse(null));
                    }
                }
            } else if (current instanceof TypeDeclaration<?> td) {
                for (FieldDeclaration fd : td.getFields()) {
                    for (VariableDeclarator v : fd.getVariables()) {
                        if (v.getNameAsString().equals(name)) {
                            return fd.isFinal();
                        }
                    }
                }
            }
            child = current;
            current = current.getParentNode().orElse(null);
        }
        return false;
    }

    private VariableDeclarator localDeclarator(Statement st, String name) {
        if (st instanceof ExpressionStmt es && es.getExpression() instanceof com.github.javaparser.ast.expr.VariableDeclarationExpr vde) {
            for (VariableDeclarator v : vde.getVariables()) {
                if (v.getNameAsString().equals(name)) {
                    return v;
                }
            }
        }
        return null;
    }

    private boolean isReassigned(Node from, String name, Node scope) {
        if (scope == null) {
            return true;
        }
        MethodDeclaration method = scope.findAncestor(MethodDeclaration.class).orElse(scope instanceof MethodDeclaration m ? m : null);
        Node searchRoot = method != null ? method : scope;
        for (AssignExpr assign : searchRoot.findAll(AssignExpr.class)) {
            if (assign.getTarget() instanceof NameExpr ne && ne.getNameAsString().equals(name)) {
                return true;
            }
        }
        for (UnaryExpr unary : searchRoot.findAll(UnaryExpr.class)) {
            if ((unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT)
                    && unary.getExpression() instanceof NameExpr ne && ne.getNameAsString().equals(name)) {
                return true;
            }
        }
        return false;
    }

    private boolean isStableReceiver(FieldAccessExpr access) {
        // this.field -> field must be final; Type.CONSTANT -> allowed
        if (access.getScope() instanceof ThisExpr) {
            Optional<TypeDeclaration> td = access.findAncestor(TypeDeclaration.class);
            if (td.isPresent()) {
                TypeDeclaration<?> declaration = td.get();
                for (FieldDeclaration fd : declaration.getFields()) {
                    for (VariableDeclarator v : fd.getVariables()) {
                        if (v.getNameAsString().equals(access.getNameAsString())) {
                            return fd.isFinal();
                        }
                    }
                }
            }
            return false;
        }
        if (access.getScope() instanceof NameExpr scopeName && !scopeName.getNameAsString().isEmpty()
                && Character.isUpperCase(scopeName.getNameAsString().charAt(0))) {
            return true; // static constant / enum constant / class-qualified access
        }
        return false;
    }

    private void tryConvertConstructor(RuleContext context, LambdaExpr lambda, ObjectCreationExpr creation) {
        if (creation.getAnonymousClassBody().isPresent() || creation.getScope().isPresent()) {
            return;
        }
        if (!forwardsParameters(lambda, creation.getArguments())) {
            return;
        }
        Type type = creation.getType();
        if (!(type instanceof ClassOrInterfaceType cit)) {
            return;
        }
        // Constructor references cannot carry type arguments (ArrayList<>::new is
        // illegal), so only the name with its scope is kept.
        String scopeName = cit.getNameWithScope();
        // Parse the reference text instead of inserting a constructed node: the
        // lexical-preserving printer otherwise keeps the diamond tokens of the old
        // lambda body and emits the illegal "ArrayList<>::new".
        Optional<Expression> parsed = RuleSupport.parseExpression(scopeName + "::new");
        if (parsed.isEmpty() || !(parsed.get() instanceof MethodReferenceExpr parsedReference)) {
            return;
        }
        AstUtils.replace(lambda, parsedReference);
        context.change(lambda, "Replaced constructor lambda with method reference " + parsedReference);
    }

    /** True when arguments are exactly the lambda parameters in declaration order. */
    private boolean forwardsParameters(LambdaExpr lambda, NodeList<Expression> arguments) {
        NodeList<Parameter> params = lambda.getParameters();
        if (params.size() != arguments.size()) {
            return false;
        }
        for (int i = 0; i < params.size(); i++) {
            if (!(arguments.get(i) instanceof NameExpr arg) || !arg.getNameAsString().equals(params.get(i).getNameAsString())) {
                return false;
            }
        }
        return true;
    }
}
