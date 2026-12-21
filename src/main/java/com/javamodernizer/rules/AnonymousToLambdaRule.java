package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.LocalClassDeclarationStmt;
import com.github.javaparser.ast.stmt.LocalRecordDeclarationStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rule 1 - anonymous inner classes implementing a single-abstract-method interface
 * become lambda expressions.
 */
public class AnonymousToLambdaRule implements Rule {

    @Override
    public String id() {
        return "anonymous-to-lambda";
    }

    @Override
    public String name() {
        return "Anonymous class → lambda";
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Converts anonymous inner classes that implement a single-abstract-method interface into lambda expressions.";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        List<ObjectCreationExpr> candidates = new ArrayList<>(cu.findAll(ObjectCreationExpr.class));
        // Innermost / last first so nested anonymous classes are handled before their parents.
        for (int i = candidates.size() - 1; i >= 0; i--) {
            ObjectCreationExpr creation = candidates.get(i);
            tryConvert(context, cu, creation);
        }
    }

    private void tryConvert(RuleContext context, CompilationUnit cu, ObjectCreationExpr creation) {
        if (creation.getAnonymousClassBody().isEmpty() || creation.getScope().isPresent()) {
            return;
        }
        if (!(creation.getType() instanceof ClassOrInterfaceType type)) {
            return;
        }
        NodeList<com.github.javaparser.ast.body.BodyDeclaration<?>> body = creation.getAnonymousClassBody().get();
        List<MethodDeclaration> methods = new ArrayList<>();
        for (com.github.javaparser.ast.body.BodyDeclaration<?> member : body) {
            if (!(member instanceof MethodDeclaration md)) {
                return; // fields, initializers, constructors or nested types: not a pure SAM implementation
            }
            methods.add(md);
        }
        if (methods.size() != 1) {
            return;
        }
        MethodDeclaration method = methods.get(0);
        String interfaceName = type.getNameAsString();

        Optional<AstUtils.SamInfo> sam = AstUtils.knownFunctionalInterface(interfaceName);
        if (sam.isEmpty()) {
            sam = AstUtils.functionalInterfaceInUnit(cu, interfaceName);
        }
        if (sam.isEmpty()) {
            context.warn(creation, "Cannot verify that '" + interfaceName
                    + "' is a functional interface; anonymous class left unchanged.");
            return;
        }
        AstUtils.SamInfo info = sam.get();
        if (!method.getNameAsString().equals(info.methodName()) || method.getParameters().size() != info.parameterCount()) {
            context.warn(creation, "Method '" + method.getNameAsString() + "' does not match the single abstract method '"
                    + info.methodName() + "' of '" + interfaceName + "'; anonymous class left unchanged.");
            return;
        }
        if (method.isStatic() || method.isAbstract() || method.isNative() || method.isSynchronized() || method.isStrictfp()) {
            context.warn(creation, "Anonymous class method has modifiers that a lambda cannot express; left unchanged.");
            return;
        }
        if (!method.getTypeParameters().isEmpty() || method.getReceiverParameter().isPresent() || method.getBody().isEmpty()) {
            context.warn(creation, "Anonymous class method cannot be expressed as a lambda; left unchanged.");
            return;
        }
        for (AnnotationExpr annotation : method.getAnnotations()) {
            String simple = annotation.getNameAsString();
            if (!(simple.equals("Override") || simple.equals("java.lang.Override"))) {
                context.warn(creation, "Anonymous class method carries annotation " + annotation
                        + " that a lambda cannot keep; left unchanged.");
                return;
            }
        }
        if (hasUnboundThisOrSuper(method.getBody().get())) {
            context.warn(creation, "Anonymous class uses 'this' or 'super', which would refer to the enclosing instance inside a lambda; left unchanged.");
            return;
        }
        String targetProblem = targetTypeProblem(creation, cu, interfaceName);
        if (targetProblem != null) {
            context.warn(creation, targetProblem);
            return;
        }

        LambdaExpr lambda = buildLambda(method);
        if (lambda == null) {
            context.warn(creation, "Could not construct an equivalent lambda expression; anonymous class left unchanged.");
            return;
        }
        AstUtils.replace(creation, lambda);
        context.change(creation, "Replaced anonymous " + interfaceName + " implementation with a lambda expression");
    }

    /**
     * Builds the lambda by parsing its source form so the lexical-preserving
     * printer lays out the body cleanly. Bodies that contain comments fall back to
     * cloning the AST nodes, which keeps the comments intact.
     */
    private LambdaExpr buildLambda(MethodDeclaration method) {
        BlockStmt body = method.getBody().get();
        boolean hasComments = body.getComment().isPresent() || !body.getAllContainedComments().isEmpty()
                || body.getOrphanComments().size() > 0;
        if (!hasComments) {
            String params = method.getParameters().stream()
                    .map(p -> {
                        Parameter copy = p.clone();
                        copy.setComment(null);
                        return copy.toString();
                    })
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("");
            List<com.github.javaparser.ast.stmt.Statement> statements = body.getStatements();
            String source;
            if (statements.size() == 1 && statements.get(0) instanceof com.github.javaparser.ast.stmt.ExpressionStmt es
                    && !(es.getExpression() instanceof com.github.javaparser.ast.expr.VariableDeclarationExpr)) {
                source = "(" + params + ") -> " + es.getExpression();
            } else if (statements.size() == 1 && statements.get(0) instanceof ReturnStmt rs && rs.getExpression().isPresent()) {
                source = "(" + params + ") -> " + rs.getExpression().get();
            } else {
                source = "(" + params + ") -> " + body;
            }
            Optional<Expression> parsed = RuleSupport.parseExpression(source);
            if (parsed.isPresent() && parsed.get() instanceof LambdaExpr parsedLambda) {
                return parsedLambda;
            }
        }
        // Fallback: construct the lambda from cloned AST nodes (preserves comments)
        LambdaExpr lambda = new LambdaExpr();
        NodeList<Parameter> parameters = new NodeList<>();
        for (Parameter p : method.getParameters()) {
            Parameter copy = p.clone();
            copy.setComment(null);
            parameters.add(copy);
        }
        lambda.setParameters(parameters);
        lambda.setBody(body.clone());
        lambda.setEnclosingParameters(true);
        return lambda;
    }

    /** Returns a reason when the expression's target type cannot accept a lambda, otherwise null. */
    private String targetTypeProblem(ObjectCreationExpr creation, CompilationUnit cu, String interfaceName) {
        Node parent = creation.getParentNode().orElse(null);
        if (parent instanceof VariableDeclarator declarator) {
            Type declared = declarator.getType();
            if (declared.isVarType()) {
                return "Anonymous class is assigned to 'var', which cannot infer a lambda type; left unchanged.";
            }
            if (!typeMatches(declared, interfaceName)) {
                return "Anonymous class is assigned to '" + declared.asString()
                        + "' rather than '" + interfaceName + "'; a lambda would not compile there, left unchanged.";
            }
            return null;
        }
        if (parent instanceof AssignExpr assign) {
            Expression target = assign.getTarget();
            String name = null;
            if (target instanceof NameExpr ne) {
                name = ne.getNameAsString();
            } else if (target instanceof FieldAccessExpr fa) {
                name = fa.getNameAsString();
            }
            Optional<Type> declared = name == null ? Optional.empty() : AstUtils.resolveVariableType(assign, name);
            if (declared.isPresent() && typeMatches(declared.get(), interfaceName)) {
                return null;
            }
            return "Cannot verify the assignment target type for the anonymous " + interfaceName + "; left unchanged.";
        }
        if (parent instanceof CastExpr cast) {
            if (typeMatches(cast.getType(), interfaceName)) {
                return null;
            }
            return "Anonymous " + interfaceName + " is cast to '" + cast.getType().asString()
                    + "'; a lambda would not compile there, left unchanged.";
        }
        if (parent instanceof ReturnStmt) {
            Optional<MethodDeclaration> enclosing = creation.findAncestor(MethodDeclaration.class);
            if (enclosing.isPresent() && typeMatches(enclosing.get().getType(), interfaceName)) {
                return null;
            }
            return "Cannot verify the method return type for the anonymous " + interfaceName + "; left unchanged.";
        }
        if (parent instanceof MethodCallExpr call) {
            if (call.getArguments().contains(creation) && hasVisibleOverloads(call)) {
                return "Call to '" + call.getNameAsString() + "' is overloaded; a lambda could change overload resolution, left unchanged.";
            }
            return null;
        }
        if (parent instanceof ObjectCreationExpr outer) {
            if (outer.getArguments().contains(creation) && hasVisibleConstructorOverloads(outer, cu)) {
                return "Constructor call is overloaded; a lambda could change overload resolution, left unchanged.";
            }
            return null;
        }
        if (parent instanceof com.github.javaparser.ast.expr.ArrayInitializerExpr) {
            return null;
        }
        return "Anonymous " + interfaceName + " appears in a context where the target type cannot be verified; left unchanged.";
    }

    private boolean typeMatches(Type declared, String interfaceName) {
        return declared instanceof ClassOrInterfaceType c && c.getNameAsString().equals(interfaceName);
    }

    private boolean hasVisibleOverloads(MethodCallExpr call) {
        Optional<TypeDeclaration> enclosing = call.findAncestor(TypeDeclaration.class);
        if (enclosing.isEmpty()) {
            return false;
        }
        TypeDeclaration<?> declaration = enclosing.get();
        int count = 0;
        for (MethodDeclaration m : declaration.getMethods()) {
            if (m.getNameAsString().equals(call.getNameAsString()) && m.getParameters().size() == call.getArguments().size()) {
                count++;
            }
        }
        return count > 1;
    }

    private boolean hasVisibleConstructorOverloads(ObjectCreationExpr creation, CompilationUnit cu) {
        String name = creation.getType().getNameAsString();
        int argc = creation.getArguments().size();
        for (TypeDeclaration<?> td : cu.findAll(TypeDeclaration.class)) {
            if (td.getNameAsString().equals(name)) {
                int count = 0;
                for (ConstructorDeclaration c : td.getConstructors()) {
                    if (c.getParameters().size() == argc) {
                        count++;
                    }
                }
                return count > 1;
            }
        }
        return false;
    }

    /** True when the subtree uses 'this' or 'super' that would be rebound inside a lambda. */
    private boolean hasUnboundThisOrSuper(Node node) {
        if (node instanceof ObjectCreationExpr nested && nested.getAnonymousClassBody().isPresent()) {
            return false; // nested anonymous class has its own 'this'
        }
        if (node instanceof LocalClassDeclarationStmt || node instanceof LocalRecordDeclarationStmt) {
            return false; // local class has its own 'this'
        }
        if (node instanceof ThisExpr thisExpr && thisExpr.getTypeName().isEmpty()) {
            return true;
        }
        if (node instanceof SuperExpr) {
            return true;
        }
        for (Node child : node.getChildNodes()) {
            if (hasUnboundThisOrSuper(child)) {
                return true;
            }
        }
        return false;
    }
}
