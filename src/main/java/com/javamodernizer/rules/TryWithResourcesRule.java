package com.javamodernizer.rules;

import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.TryStmt;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Rule 5 - try/finally blocks whose only final action is closing a resource
 * declared immediately before (or at the top of) the try block become
 * try-with-resources statements.
 */
public class TryWithResourcesRule implements Rule {

    @Override
    public String id() {
        return "try-with-resources";
    }

    @Override
    public String name() {
        return "Try-with-resources";
    }

    @Override
    public int order() {
        return 40;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Converts try/finally blocks that only close() a resource into try-with-resources statements.";
    }

    @Override
    public void apply(RuleContext context) {
        List<TryStmt> tries = new ArrayList<>(context.compilationUnit().findAll(TryStmt.class));
        for (int i = tries.size() - 1; i >= 0; i--) {
            tryConvert(context, tries.get(i));
        }
    }

    private void tryConvert(RuleContext context, TryStmt tryStmt) {
        if (!tryStmt.getResources().isEmpty() || tryStmt.getFinallyBlock().isEmpty()) {
            return;
        }
        BlockStmt finallyBlock = tryStmt.getFinallyBlock().get();
        if (finallyBlock.getStatements().isEmpty()) {
            return;
        }
        String resourceName = closedVariable(finallyBlock);
        if (resourceName == null) {
            if (mentionsCloseCall(finallyBlock)) {
                context.warn(tryStmt, "finally block is not a simple close() of one resource; left unchanged.");
            }
            return;
        }

        // Pattern A: declaration is the statement immediately before the try in the same block
        BlockStmt parentBlock = null;
        int declarationIndex = -1;
        if (tryStmt.getParentNode().orElse(null) instanceof BlockStmt block) {
            int tryIndex = block.getStatements().indexOf(tryStmt);
            if (tryIndex > 0) {
                VariableDeclarationExpr vde = singleDeclaration(block.getStatement(tryIndex - 1), resourceName);
                if (vde != null) {
                    parentBlock = block;
                    declarationIndex = tryIndex - 1;
                }
            }
        }
        // Pattern B: declaration is the first statement inside the try block
        VariableDeclarationExpr vde = null;
        boolean insideTry = false;
        if (parentBlock != null) {
            vde = singleDeclaration(parentBlock.getStatement(declarationIndex), resourceName);
        } else if (!tryStmt.getTryBlock().getStatements().isEmpty()) {
            vde = singleDeclaration(tryStmt.getTryBlock().getStatement(0), resourceName);
            insideTry = vde != null;
        }
        if (vde == null) {
            context.warn(tryStmt, "Cannot find a local declaration of '" + resourceName
                    + "' directly before or at the top of the try block; left unchanged.");
            return;
        }
        VariableDeclarator declarator = vde.getVariable(0);
        if (declarator.getInitializer().isEmpty()) {
            context.warn(tryStmt, "Resource '" + resourceName + "' has no initializer; left unchanged.");
            return;
        }
        if (!AstUtils.isKnownAutoCloseable(declarator.getType(), context.compilationUnit())) {
            context.warn(tryStmt, "Cannot verify that '" + declarator.getType().asString()
                    + "' implements AutoCloseable; try/finally left unchanged.");
            return;
        }
        if (isReassigned(tryStmt, resourceName)) {
            context.warn(tryStmt, "Resource '" + resourceName + "' is reassigned; try-with-resources requires an effectively final variable, left unchanged.");
            return;
        }
        if (!insideTry && parentBlock != null) {
            int tryIndex = parentBlock.getStatements().indexOf(tryStmt);
            if (referencedAfter(parentBlock, tryIndex, resourceName) || referencedInCatches(tryStmt, resourceName)) {
                context.warn(tryStmt, "Resource '" + resourceName
                        + "' is used outside the try block; moving it into try-with-resources would change its scope, left unchanged.");
                return;
            }
        }

        if (insideTry) {
            tryStmt.getTryBlock().getStatements().remove(0);
        } else {
            parentBlock.getStatements().remove(declarationIndex);
        }
        tryStmt.setResources(new NodeList<>(vde));
        tryStmt.removeFinallyBlock();
        context.change(tryStmt, "Converted try/finally closing '" + resourceName + "' into try-with-resources");
    }

    /** Returns the variable name closed by a simple finally block, or null when not a close pattern. */
    private String closedVariable(BlockStmt finallyBlock) {
        if (finallyBlock.getStatements().size() != 1) {
            return null;
        }
        Statement only = finallyBlock.getStatement(0);
        if (only instanceof ExpressionStmt es) {
            return closeCallVariable(es.getExpression());
        }
        if (only instanceof IfStmt ifStmt && ifStmt.getElseStmt().isEmpty()) {
            String guarded = nullCheckedVariable(ifStmt.getCondition());
            if (guarded == null) {
                return null;
            }
            Statement thenStmt = ifStmt.getThenStmt();
            if (thenStmt instanceof ExpressionStmt es) {
                String closed = closeCallVariable(es.getExpression());
                return guarded.equals(closed) ? closed : null;
            }
            if (thenStmt instanceof BlockStmt thenBlock && thenBlock.getStatements().size() == 1
                    && thenBlock.getStatement(0) instanceof ExpressionStmt es) {
                String closed = closeCallVariable(es.getExpression());
                return guarded.equals(closed) ? closed : null;
            }
        }
        return null;
    }

    private String closeCallVariable(Expression expression) {
        if (expression instanceof MethodCallExpr call && call.getNameAsString().equals("close")
                && call.getArguments().isEmpty() && call.getTypeArguments().isEmpty()
                && call.getScope().orElse(null) instanceof NameExpr scope) {
            return scope.getNameAsString();
        }
        return null;
    }

    private String nullCheckedVariable(Expression condition) {
        if (condition instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.NOT_EQUALS) {
            if (binary.getLeft() instanceof NameExpr ne && binary.getRight() instanceof NullLiteralExpr) {
                return ne.getNameAsString();
            }
            if (binary.getRight() instanceof NameExpr ne && binary.getLeft() instanceof NullLiteralExpr) {
                return ne.getNameAsString();
            }
        }
        return null;
    }

    private boolean mentionsCloseCall(BlockStmt block) {
        return block.findAll(MethodCallExpr.class).stream().anyMatch(c -> c.getNameAsString().equals("close"));
    }

    private VariableDeclarationExpr singleDeclaration(Statement statement, String name) {
        if (statement instanceof ExpressionStmt es
                && es.getExpression() instanceof VariableDeclarationExpr vde
                && vde.getVariables().size() == 1
                && vde.getVariable(0).getNameAsString().equals(name)) {
            return vde;
        }
        return null;
    }

    private boolean isReassigned(TryStmt tryStmt, String name) {
        for (AssignExpr assign : tryStmt.findAll(AssignExpr.class)) {
            if (assign.getTarget() instanceof NameExpr ne && ne.getNameAsString().equals(name)) {
                return true;
            }
        }
        for (UnaryExpr unary : tryStmt.findAll(UnaryExpr.class)) {
            if (unary.getExpression() instanceof NameExpr ne && ne.getNameAsString().equals(name)
                    && (unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT)) {
                return true;
            }
        }
        return false;
    }

    private boolean referencedAfter(BlockStmt block, int tryIndex, String name) {
        for (int i = tryIndex + 1; i < block.getStatements().size(); i++) {
            if (references(block.getStatement(i), name)) {
                return true;
            }
        }
        return false;
    }

    private boolean referencedInCatches(TryStmt tryStmt, String name) {
        for (CatchClause clause : tryStmt.getCatchClauses()) {
            if (references(clause, name)) {
                return true;
            }
        }
        return false;
    }

    private boolean references(com.github.javaparser.ast.Node node, String name) {
        return node.findAll(NameExpr.class).stream().anyMatch(ne -> ne.getNameAsString().equals(name));
    }
}
