package com.javamodernizer.rules;

import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.BreakStmt;
import com.github.javaparser.ast.stmt.ContinueStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.ThrowStmt;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rule 10 - {@code instanceof} checks followed by a cast become pattern matching
 * for instanceof (Java 16+). Handles casts at the start of the then-branch and
 * guard clauses ({@code if (!(x instanceof T)) return;} followed by a cast).
 */
public class InstanceofPatternRule implements Rule {

    @Override
    public String id() {
        return "instanceof-pattern";
    }

    @Override
    public String name() {
        return "Pattern matching for instanceof";
    }

    @Override
    public int order() {
        return 120;
    }

    @Override
    public int minVersion() {
        return 16;
    }

    @Override
    public String description() {
        return "Combines instanceof checks with the immediately following cast into a pattern variable.";
    }

    @Override
    public void apply(RuleContext context) {
        List<IfStmt> ifStatements = new ArrayList<>(context.compilationUnit().findAll(IfStmt.class));
        for (int i = ifStatements.size() - 1; i >= 0; i--) {
            IfStmt ifStmt = ifStatements.get(i);
            if (tryThenBranchCast(context, ifStmt)) {
                continue;
            }
            tryGuardClause(context, ifStmt);
        }
    }

    // ------------------------------------------------------------------
    // if (x instanceof T) { T y = (T) x; ... }  ->  if (x instanceof T y) { ... }
    // ------------------------------------------------------------------

    private boolean tryThenBranchCast(RuleContext context, IfStmt ifStmt) {
        if (!(ifStmt.getCondition() instanceof InstanceOfExpr ioe) || ioe.getPattern().isPresent()) {
            return false;
        }
        if (!(ioe.getExpression() instanceof NameExpr x)) {
            if (containsClassicInstanceof(ifStmt.getCondition())) {
                context.warn(ifStmt, "instanceof operand is not a simple variable, so it cannot be reused as a pattern variable; left unchanged.");
            }
            return false;
        }
        if (!(ifStmt.getThenStmt() instanceof BlockStmt thenBlock) || thenBlock.getStatements().isEmpty()) {
            return false;
        }
        String castVar = castDeclarationVariable(thenBlock.getStatement(0), x.getNameAsString(), ioe);
        if (castVar == null) {
            return false;
        }
        String typeText = ioe.getType().asString();
        Optional<Expression> newCondition = RuleSupport.parseExpression(
                x.toString() + " instanceof " + typeText + " " + castVar);
        if (newCondition.isEmpty()) {
            return false;
        }
        ifStmt.setCondition(newCondition.get());
        thenBlock.getStatements().remove(0);
        context.change(ifStmt, "Replaced instanceof plus cast with pattern variable '" + castVar + "'");
        return true;
    }

    // ------------------------------------------------------------------
    // if (!(x instanceof T)) { return; } T y = (T) x;  ->  if (!(x instanceof T y)) { return; }
    // ------------------------------------------------------------------

    private void tryGuardClause(RuleContext context, IfStmt ifStmt) {
        if (ifStmt.getElseStmt().isPresent()) {
            return;
        }
        InstanceOfExpr ioe = negatedInstanceof(ifStmt.getCondition());
        if (ioe == null || ioe.getPattern().isPresent()) {
            return;
        }
        if (!(ioe.getExpression() instanceof NameExpr x)) {
            return;
        }
        if (!cannotCompleteNormally(ifStmt.getThenStmt())) {
            return;
        }
        if (!(ifStmt.getParentNode().orElse(null) instanceof BlockStmt block)) {
            return;
        }
        int index = block.getStatements().indexOf(ifStmt);
        if (index < 0 || index + 1 >= block.getStatements().size()) {
            return;
        }
        Statement next = block.getStatement(index + 1);
        String castVar = castDeclarationVariable(next, x.getNameAsString(), ioe);
        if (castVar == null) {
            return;
        }
        String typeText = ioe.getType().asString();
        Optional<Expression> newCondition = RuleSupport.parseExpression(
                "!(" + x + " instanceof " + typeText + " " + castVar + ")");
        if (newCondition.isEmpty()) {
            return;
        }
        ifStmt.setCondition(newCondition.get());
        block.getStatements().remove(index + 1);
        context.change(ifStmt, "Replaced negated instanceof guard plus cast with pattern variable '" + castVar + "'");
    }

    private InstanceOfExpr negatedInstanceof(Expression condition) {
        if (condition instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT
                && unary.getExpression() instanceof EnclosedExpr enclosed
                && enclosed.getInner() instanceof InstanceOfExpr ioe) {
            return ioe;
        }
        return null;
    }

    private boolean containsClassicInstanceof(Expression expression) {
        return expression.findAll(InstanceOfExpr.class).stream().anyMatch(i -> i.getPattern().isEmpty());
    }

    /**
     * Returns the variable name when {@code statement} is exactly
     * {@code T y = (T) x;} where T matches the instanceof type and x the operand.
     */
    private String castDeclarationVariable(Statement statement, String operandName, InstanceOfExpr ioe) {
        if (!(statement instanceof ExpressionStmt es) || !(es.getExpression() instanceof VariableDeclarationExpr vde)) {
            return null;
        }
        if (vde.getVariables().size() != 1) {
            return null;
        }
        com.github.javaparser.ast.body.VariableDeclarator declarator = vde.getVariable(0);
        if (!declarator.getInitializer().isPresent() || !(declarator.getInitializer().get() instanceof CastExpr cast)) {
            return null;
        }
        if (!(cast.getExpression() instanceof NameExpr castOperand) || !castOperand.getNameAsString().equals(operandName)) {
            return null;
        }
        if (!AstUtils.sameTypeText(cast.getType(), ioe.getType()) || !AstUtils.sameTypeText(declarator.getType(), ioe.getType())) {
            return null;
        }
        if (!declarator.getType().getAnnotations().isEmpty()) {
            return null;
        }
        return declarator.getNameAsString();
    }

    private boolean cannotCompleteNormally(Statement statement) {
        if (statement instanceof BlockStmt block) {
            if (block.getStatements().isEmpty()) {
                return false;
            }
            return cannotCompleteNormally(block.getStatement(block.getStatements().size() - 1));
        }
        return statement instanceof ReturnStmt || statement instanceof ThrowStmt
                || statement instanceof BreakStmt || statement instanceof ContinueStmt;
    }
}
