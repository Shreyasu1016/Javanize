package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.ArrayCreationExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.VarType;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rule 4 - explicit local variable types become {@code var} when the initializer's
 * type is syntactically obvious and identical to the declared type.
 */
public class VarLocalRule implements Rule {

    @Override
    public String id() {
        return "var-local";
    }

    @Override
    public String name() {
        return "Local variable type inference (var)";
    }

    @Override
    public int order() {
        return 150;
    }

    @Override
    public int minVersion() {
        return 10;
    }

    @Override
    public String description() {
        return "Uses 'var' for local variables, try-with-resources variables and for-each variables whose type is obvious.";
    }

    @Override
    public void apply(RuleContext context) {
        // Local variable declarations (plain statements and try-with-resources)
        List<VariableDeclarationExpr> declarations = new ArrayList<>(context.compilationUnit().findAll(VariableDeclarationExpr.class));
        for (int i = declarations.size() - 1; i >= 0; i--) {
            tryLocal(context, declarations.get(i));
        }
        // Enhanced-for variables
        List<ForEachStmt> loops = new ArrayList<>(context.compilationUnit().findAll(ForEachStmt.class));
        for (int i = loops.size() - 1; i >= 0; i--) {
            ForEachStmt loop = loops.get(i);
            VariableDeclarationExpr variable = loop.getVariable();
            if (variable.getVariables().size() != 1 || variable.getCommonType().isVarType() || variable.getCommonType().isUnknownType()) {
                continue;
            }
            if (!variable.getCommonType().getAnnotations().isEmpty()) {
                continue;
            }
            String declared = variable.getCommonType().asString();
            variable.getVariable(0).setType(new VarType());
            context.change(loop, "Replaced for-each element type '" + declared + "' with 'var'");
        }
    }

    private void tryLocal(RuleContext context, VariableDeclarationExpr vde) {
        Node parent = vde.getParentNode().orElse(null);
        boolean allowedParent = parent instanceof ExpressionStmt || parent instanceof TryStmt;
        if (!allowedParent) {
            return; // fields, for-loop initializers, etc.
        }
        if (vde.getVariables().size() != 1) {
            return;
        }
        VariableDeclarator declarator = vde.getVariable(0);
        Type declared = declarator.getType();
        if (declared.isVarType() || declared.isUnknownType() || !declared.getAnnotations().isEmpty()) {
            return;
        }
        if (declarator.getInitializer().isEmpty()) {
            return;
        }
        Optional<Type> obvious = obviousType(declarator.getInitializer().get());
        if (obvious.isEmpty()) {
            return;
        }
        if (!AstUtils.sameTypeText(declared, obvious.get())) {
            return; // the declared type is wider/different: var would change the static type
        }
        declarator.setType(new VarType());
        context.change(vde, "Replaced obvious local type '" + declared.asString() + "' with 'var'");
    }

    /** The exact type an initializer would receive under {@code var}, when syntactically obvious. */
    private Optional<Type> obviousType(Expression expression) {
        if (expression instanceof IntegerLiteralExpr) {
            return Optional.of(new PrimitiveType(PrimitiveType.Primitive.INT));
        }
        if (expression instanceof LongLiteralExpr) {
            return Optional.of(new PrimitiveType(PrimitiveType.Primitive.LONG));
        }
        if (expression instanceof DoubleLiteralExpr d) {
            String v = d.getValue();
            boolean isFloat = v.endsWith("f") || v.endsWith("F");
            return Optional.of(new PrimitiveType(isFloat ? PrimitiveType.Primitive.FLOAT : PrimitiveType.Primitive.DOUBLE));
        }
        if (expression instanceof BooleanLiteralExpr) {
            return Optional.of(new PrimitiveType(PrimitiveType.Primitive.BOOLEAN));
        }
        if (expression instanceof CharLiteralExpr) {
            return Optional.of(new PrimitiveType(PrimitiveType.Primitive.CHAR));
        }
        if (expression instanceof StringLiteralExpr || expression instanceof TextBlockLiteralExpr) {
            return Optional.of(new ClassOrInterfaceType(null, "String"));
        }
        if (expression instanceof EnclosedExpr enclosed) {
            return obviousType(enclosed.getInner());
        }
        if (expression instanceof UnaryExpr unary) {
            switch (unary.getOperator()) {
                case MINUS, PLUS, BITWISE_COMPLEMENT -> {
                    return obviousType(unary.getExpression());
                }
                case LOGICAL_COMPLEMENT -> {
                    return Optional.of(new PrimitiveType(PrimitiveType.Primitive.BOOLEAN));
                }
                default -> {
                    return Optional.empty();
                }
            }
        }
        if (expression instanceof ObjectCreationExpr creation) {
            if (creation.getAnonymousClassBody().isPresent()) {
                return Optional.empty();
            }
            if (!(creation.getType() instanceof ClassOrInterfaceType cit)) {
                return Optional.empty();
            }
            if (cit.getTypeArguments().isPresent() && cit.getTypeArguments().get().isEmpty()) {
                return Optional.empty(); // diamond + var would infer Object
            }
            return Optional.of(cit.clone());
        }
        if (expression instanceof ArrayCreationExpr creation) {
            int levels = creation.getLevels().size();
            Type type = creation.getElementType().clone();
            for (int i = 0; i < levels; i++) {
                type = new ArrayType(type);
            }
            return Optional.of(type);
        }
        if (expression instanceof CastExpr cast) {
            if (cast.getType() instanceof com.github.javaparser.ast.type.IntersectionType) {
                return Optional.empty();
            }
            return Optional.of(cast.getType().clone());
        }
        if (expression instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.PLUS) {
            if (isDefinitelyString(binary.getLeft()) || isDefinitelyString(binary.getRight())) {
                return Optional.of(new ClassOrInterfaceType(null, "String"));
            }
            Optional<PrimitiveType.Primitive> left = numericLiteralType(binary.getLeft());
            Optional<PrimitiveType.Primitive> right = numericLiteralType(binary.getRight());
            if (left.isPresent() && right.isPresent()) {
                return Optional.of(new PrimitiveType(numericPromotion(left.get(), right.get())));
            }
        }
        if (expression instanceof BinaryExpr binary) {
            Optional<PrimitiveType.Primitive> left = numericLiteralType(binary.getLeft());
            Optional<PrimitiveType.Primitive> right = numericLiteralType(binary.getRight());
            if (left.isPresent() && right.isPresent() && isArithmetic(binary.getOperator())) {
                return Optional.of(new PrimitiveType(numericPromotion(left.get(), right.get())));
            }
        }
        return Optional.empty();
    }

    private boolean isArithmetic(BinaryExpr.Operator op) {
        return op == BinaryExpr.Operator.MINUS || op == BinaryExpr.Operator.MULTIPLY
                || op == BinaryExpr.Operator.DIVIDE || op == BinaryExpr.Operator.REMAINDER
                || op == BinaryExpr.Operator.BINARY_AND || op == BinaryExpr.Operator.BINARY_OR
                || op == BinaryExpr.Operator.XOR || op == BinaryExpr.Operator.LEFT_SHIFT
                || op == BinaryExpr.Operator.SIGNED_RIGHT_SHIFT || op == BinaryExpr.Operator.UNSIGNED_RIGHT_SHIFT;
    }

    private Optional<PrimitiveType.Primitive> numericLiteralType(Expression expression) {
        if (expression instanceof EnclosedExpr enclosed) {
            return numericLiteralType(enclosed.getInner());
        }
        if (expression instanceof UnaryExpr unary && (unary.getOperator() == UnaryExpr.Operator.MINUS || unary.getOperator() == UnaryExpr.Operator.PLUS)) {
            return numericLiteralType(unary.getExpression());
        }
        Optional<Type> t = obviousType(expression);
        if (t.isPresent() && t.get().isPrimitiveType()) {
            PrimitiveType.Primitive p = t.get().asPrimitiveType().getType();
            if (p == PrimitiveType.Primitive.INT || p == PrimitiveType.Primitive.LONG
                    || p == PrimitiveType.Primitive.FLOAT || p == PrimitiveType.Primitive.DOUBLE) {
                return Optional.of(p);
            }
        }
        return Optional.empty();
    }

    private PrimitiveType.Primitive numericPromotion(PrimitiveType.Primitive a, PrimitiveType.Primitive b) {
        if (a == PrimitiveType.Primitive.DOUBLE || b == PrimitiveType.Primitive.DOUBLE) {
            return PrimitiveType.Primitive.DOUBLE;
        }
        if (a == PrimitiveType.Primitive.FLOAT || b == PrimitiveType.Primitive.FLOAT) {
            return PrimitiveType.Primitive.FLOAT;
        }
        if (a == PrimitiveType.Primitive.LONG || b == PrimitiveType.Primitive.LONG) {
            return PrimitiveType.Primitive.LONG;
        }
        return PrimitiveType.Primitive.INT;
    }

    /** Conservative check that an expression is definitely a String (so '+' is concatenation). */
    private boolean isDefinitelyString(Expression expression) {
        if (expression instanceof StringLiteralExpr || expression instanceof TextBlockLiteralExpr) {
            return true;
        }
        if (expression instanceof EnclosedExpr enclosed) {
            return isDefinitelyString(enclosed.getInner());
        }
        if (expression instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.PLUS) {
            return isDefinitelyString(binary.getLeft()) || isDefinitelyString(binary.getRight());
        }
        if (expression instanceof NameExpr ne) {
            return AstUtils.resolveVariableType(expression, ne.getNameAsString())
                    .map(AstUtils::isStringType).orElse(false);
        }
        if (expression instanceof FieldAccessExpr fa) {
            return AstUtils.resolveVariableType(expression, fa.getNameAsString())
                    .map(AstUtils::isStringType).orElse(false);
        }
        return false;
    }
}
