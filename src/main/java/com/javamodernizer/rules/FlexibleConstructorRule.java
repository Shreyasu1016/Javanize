package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.Optional;

/**
 * Rule (suggestion only) - detects static helper calls used to validate or
 * compute arguments of {@code super(...)} / {@code this(...)} and suggests
 * moving those checks before the explicit constructor invocation, which Java 25
 * flexible constructor bodies allow (JEP 513).
 * <p>
 * The rule never rewrites code: moving statements across the constructor
 * invocation requires whole-constructor reasoning that is left to the developer.
 */
public class FlexibleConstructorRule implements Rule {

    @Override
    public String id() {
        return "flexible-constructor";
    }

    @Override
    public String name() {
        return "Flexible constructor bodies (suggestion)";
    }

    @Override
    public int order() {
        return 195;
    }

    @Override
    public int minVersion() {
        return 25;
    }

    @Override
    public String description() {
        return "Suggests moving static validation/computation helpers out of super(...)/this(...) arguments into the constructor body before the explicit invocation (JEP 513); never rewrites code.";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        for (ConstructorDeclaration constructor : cu.findAll(ConstructorDeclaration.class)) {
            Optional<ExplicitConstructorInvocationStmt> invocation = constructor.getBody().getStatements().stream()
                    .filter(ExplicitConstructorInvocationStmt.class::isInstance)
                    .map(ExplicitConstructorInvocationStmt.class::cast)
                    .findFirst();
            if (invocation.isEmpty()) {
                continue;
            }
            ExplicitConstructorInvocationStmt statement = invocation.get();
            for (int i = 0; i < statement.getArguments().size(); i++) {
                Expression argument = statement.getArgument(i);
                if (!(argument instanceof MethodCallExpr call) || !isStaticHelperOfSameClass(constructor, call)) {
                    continue;
                }
                context.warn(call, "Argument " + (i + 1) + " of '" + (statement.isThis() ? "this" : "super")
                        + "(...)' calls static helper '" + call.getNameAsString() + "(...)'. With flexible constructor "
                        + "bodies (JEP 513) the validation could run before the explicit constructor invocation. "
                        + "Suggestion only - left unchanged.");
            }
        }
    }

    private boolean isStaticHelperOfSameClass(Node from, MethodCallExpr call) {
        if (call.getScope().isPresent()) {
            TypeDeclaration<?> type = from.findAncestor(TypeDeclaration.class).orElse(null);
            if (type == null || !(call.getScope().get() instanceof NameExpr scope)
                    || !scope.getNameAsString().equals(type.getNameAsString())) {
                return false;
            }
        }
        TypeDeclaration<?> type = from.findAncestor(TypeDeclaration.class).orElse(null);
        if (type == null) {
            return false;
        }
        for (MethodDeclaration method : type.getMethods()) {
            if (method.getNameAsString().equals(call.getNameAsString())
                    && method.getParameters().size() == call.getArguments().size()
                    && method.isStatic()) {
                return true;
            }
        }
        return false;
    }
}
