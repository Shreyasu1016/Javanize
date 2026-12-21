package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.type.Type;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rule - Java 21 sequenced collections (JEP 431) replace index arithmetic on
 * lists whose declared type is known in the same file:
 * <ul>
 *   <li>{@code list.get(0)} becomes {@code list.getFirst()},</li>
 *   <li>{@code list.get(list.size() - 1)} becomes {@code list.getLast()},</li>
 *   <li>{@code list.remove(list.size() - 1)} becomes {@code list.removeLast()},</li>
 *   <li>a reverse index loop that only reads {@code list.get(i)} becomes
 *       {@code for (var item : list.reversed())}.</li>
 * </ul>
 * The receiver type must be a known {@code List} implementation and, for the
 * loop rewrite, the body must neither modify the list nor use the index for
 * anything else.
 */
public class SequencedCollectionsRule implements Rule {

    @Override
    public String id() {
        return "sequenced-collections";
    }

    @Override
    public String name() {
        return "Sequenced collections (getFirst / getLast / reversed)";
    }

    @Override
    public int order() {
        return 185;
    }

    @Override
    public int minVersion() {
        return 21;
    }

    @Override
    public String description() {
        return "Replaces list.get(0), list.get(list.size()-1) and list.remove(list.size()-1) with getFirst(), getLast() and removeLast(), and reverse index loops with reversed() (Java 21).";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        convertAccessors(context, cu);
        convertReverseLoops(context, cu);
    }

    private void convertAccessors(RuleContext context, CompilationUnit cu) {
        for (MethodCallExpr call : new ArrayList<>(cu.findAll(MethodCallExpr.class))) {
            String method = call.getNameAsString();
            if (!method.equals("get") && !method.equals("remove")) {
                continue;
            }
            if (call.getArguments().size() != 1) {
                continue;
            }
            if (!(call.getScope().orElse(null) instanceof NameExpr receiver)) {
                continue;
            }
            Optional<Type> type = AstUtils.resolveVariableType(call, receiver.getNameAsString());
            if (type.isEmpty() || !AstUtils.isKnownListType(type.get())) {
                continue;
            }
            Expression argument = call.getArgument(0);
            String replacement = null;
            if (method.equals("get") && isZero(argument)) {
                replacement = "getFirst";
            } else if (method.equals("get") && isLastIndex(argument, receiver.getNameAsString())) {
                replacement = "getLast";
            } else if (method.equals("remove") && isLastIndex(argument, receiver.getNameAsString())) {
                replacement = "removeLast";
            }
            if (replacement == null) {
                continue;
            }
            Optional<Expression> parsed = RuleSupport.parseExpression(
                    receiver.getNameAsString() + "." + replacement + "()");
            if (parsed.isEmpty()) {
                continue;
            }
            context.change(call, "Replaced '" + call + "' with '" + parsed.get() + "'");
            AstUtils.replace(call, parsed.get());
        }
    }

    private boolean isZero(Expression expression) {
        return expression instanceof IntegerLiteralExpr literal && literal.getValue().equals("0");
    }

    private boolean isLastIndex(Expression expression, String receiver) {
        if (!(expression instanceof BinaryExpr binary) || binary.getOperator() != BinaryExpr.Operator.MINUS) {
            return false;
        }
        if (!(binary.getRight() instanceof IntegerLiteralExpr one) || !one.getValue().equals("1")) {
            return false;
        }
        if (!(binary.getLeft() instanceof MethodCallExpr size)
                || !size.getNameAsString().equals("size")
                || !size.getArguments().isEmpty()) {
            return false;
        }
        return size.getScope().orElse(null) instanceof NameExpr scope
                && scope.getNameAsString().equals(receiver);
    }

    private void convertReverseLoops(RuleContext context, CompilationUnit cu) {
        for (ForStmt loop : new ArrayList<>(cu.findAll(ForStmt.class))) {
            String listName = reverseLoopList(loop);
            if (listName == null) {
                continue;
            }
            String indexName = loop.getInitialization().get(0).asVariableDeclarationExpr()
                    .getVariable(0).getNameAsString();
            Optional<Type> type = AstUtils.resolveVariableType(loop, listName);
            if (type.isEmpty() || !AstUtils.isKnownListType(type.get())) {
                continue;
            }
            if (!(loop.getBody() instanceof BlockStmt body)) {
                continue;
            }
            List<MethodCallExpr> reads = new ArrayList<>();
            boolean unsafe = false;
            for (NameExpr name : body.findAll(NameExpr.class)) {
                if (name.getNameAsString().equals(indexName)) {
                    Node parent = name.getParentNode().orElse(null);
                    if (!(parent instanceof MethodCallExpr get)
                            || !get.getNameAsString().equals("get")
                            || get.getArguments().size() != 1) {
                        unsafe = true;
                        break;
                    }
                    reads.add(get);
                } else if (name.getNameAsString().equals(listName)) {
                    Node parent = name.getParentNode().orElse(null);
                    if (!(parent instanceof MethodCallExpr get) || !get.getNameAsString().equals("get")) {
                        unsafe = true;
                        break;
                    }
                }
            }
            if (unsafe || reads.isEmpty()) {
                continue;
            }
            String item = AstUtils.freshName("item", loop);
            BlockStmt newBody = body.clone();
            for (MethodCallExpr get : newBody.findAll(MethodCallExpr.class)) {
                boolean isRead = get.getNameAsString().equals("get")
                        && get.getArguments().size() == 1
                        && get.getArgument(0) instanceof NameExpr index
                        && index.getNameAsString().equals(indexName)
                        && get.getScope().orElse(null) instanceof NameExpr scope
                        && scope.getNameAsString().equals(listName);
                if (isRead) {
                    get.replace(new NameExpr(item));
                }
            }
            Optional<Statement> parsed = RuleSupport.parseStatement(
                    "for (var " + item + " : " + listName + ".reversed()) " + newBody);
            if (parsed.isEmpty()) {
                continue;
            }
            context.change(loop, "Replaced reverse index loop over '" + listName + "' with '"
                    + listName + ".reversed()'");
            AstUtils.replace(loop, parsed.get());
        }
    }

    /** The list name of a {@code for (int i = list.size() - 1; i >= 0; i--)} header, or null. */
    private String reverseLoopList(ForStmt loop) {
        if (loop.getInitialization().size() != 1
                || !(loop.getInitialization().get(0) instanceof VariableDeclarationExpr init)
                || init.getVariables().size() != 1) {
            return null;
        }
        VariableDeclarator index = init.getVariable(0);
        if (!index.getType().isPrimitiveType() || index.getInitializer().isEmpty()) {
            return null;
        }
        if (!(index.getInitializer().get() instanceof BinaryExpr start)
                || start.getOperator() != BinaryExpr.Operator.MINUS
                || !(start.getRight() instanceof IntegerLiteralExpr one)
                || !one.getValue().equals("1")
                || !(start.getLeft() instanceof MethodCallExpr size)
                || !size.getNameAsString().equals("size")
                || !size.getArguments().isEmpty()
                || !(size.getScope().orElse(null) instanceof NameExpr list)) {
            return null;
        }
        if (loop.getCompare().isEmpty()
                || !(loop.getCompare().get() instanceof BinaryExpr compare)
                || compare.getOperator() != BinaryExpr.Operator.GREATER_EQUALS
                || !(compare.getLeft() instanceof NameExpr left)
                || !left.getNameAsString().equals(index.getNameAsString())
                || !(compare.getRight() instanceof IntegerLiteralExpr zero)
                || !zero.getValue().equals("0")) {
            return null;
        }
        if (loop.getUpdate().size() != 1 || !isDecrement(loop.getUpdate().get(0), index.getNameAsString())) {
            return null;
        }
        return list.getNameAsString();
    }

    private boolean isDecrement(Expression update, String index) {
        if (update instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT
                && unary.getExpression() instanceof NameExpr name && name.getNameAsString().equals(index)) {
            return true;
        }
        if (update instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT
                && unary.getExpression() instanceof NameExpr name && name.getNameAsString().equals(index)) {
            return true;
        }
        return update instanceof AssignExpr assign
                && assign.getOperator() == AssignExpr.Operator.MINUS
                && assign.getTarget() instanceof NameExpr target && target.getNameAsString().equals(index)
                && assign.getValue() instanceof IntegerLiteralExpr one && one.getValue().equals("1");
    }
}
