package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.VarType;
import com.github.javaparser.ast.type.WildcardType;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Rule 6 - index-based for loops over arrays and Lists become enhanced for-each
 * loops, but only when the index is used exclusively to read elements.
 */
public class EnhancedForRule implements Rule {

    private static final Set<String> COLLECTION_MUTATORS = Set.of(
            "add", "addAll", "remove", "removeAll", "retainAll", "clear", "set", "sort",
            "replaceAll", "removeIf", "iterator", "listIterator", "addFirst", "addLast",
            "removeFirst", "removeLast", "poll", "pollFirst", "pollLast", "offer", "push", "pop");

    @Override
    public String id() {
        return "enhanced-for";
    }

    @Override
    public String name() {
        return "Index loop → enhanced for";
    }

    @Override
    public int order() {
        return 50;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Converts index-based for loops over arrays and Lists into enhanced for-each loops when the index is only used for element access.";
    }

    @Override
    public void apply(RuleContext context) {
        List<ForStmt> loops = new ArrayList<>(context.compilationUnit().findAll(ForStmt.class));
        for (int k = loops.size() - 1; k >= 0; k--) {
            tryConvert(context, loops.get(k));
        }
    }

    private enum Kind { ARRAY, LIST }

    private record Bound(Kind kind, String name) {
    }

    private void tryConvert(RuleContext context, ForStmt loop) {
        if (loop.getInitialization().size() != 1 || loop.getCompare().isEmpty() || loop.getUpdate().size() != 1) {
            return;
        }
        if (!(loop.getInitialization().get(0) instanceof VariableDeclarationExpr init) || init.getVariables().size() != 1) {
            return;
        }
        VariableDeclarator index = init.getVariable(0);
        if (!index.getType().isPrimitiveType() || index.getType().asPrimitiveType().getType() != PrimitiveType.Primitive.INT) {
            return;
        }
        if (index.getInitializer().isEmpty() || !(index.getInitializer().get() instanceof IntegerLiteralExpr zero)
                || !zero.getValue().equals("0")) {
            return;
        }
        String indexName = index.getNameAsString();

        if (!(loop.getCompare().get() instanceof BinaryExpr compare) || compare.getOperator() != BinaryExpr.Operator.LESS) {
            return;
        }
        if (!(compare.getLeft() instanceof NameExpr left) || !left.getNameAsString().equals(indexName)) {
            return;
        }
        if (!isIncrement(loop.getUpdate().get(0), indexName)) {
            return;
        }
        Bound bound = parseBound(compare.getRight());
        if (bound == null) {
            return;
        }

        Type resolved = AstUtils.resolveVariableType(loop, bound.name()).orElse(null);
        Type elementType;
        if (bound.kind() == Kind.ARRAY) {
            if (!(resolved instanceof ArrayType arrayType)) {
                context.warn(loop, "Cannot verify that '" + bound.name() + "' is an array; index loop left unchanged.");
                return;
            }
            elementType = arrayType.getComponentType().clone();
        } else {
            if (!(resolved instanceof ClassOrInterfaceType cit) || !AstUtils.isKnownListType(cit)) {
                context.warn(loop, "Cannot verify that '" + bound.name() + "' is a List; index loop left unchanged.");
                return;
            }
            if (cit.getTypeArguments().isPresent() && cit.getTypeArguments().get().size() == 1) {
                Type arg = cit.getTypeArguments().get().get(0);
                if (arg instanceof WildcardType) {
                    elementType = null;
                } else {
                    elementType = arg.clone();
                }
            } else if (!cit.getTypeArguments().isPresent()) {
                elementType = new ClassOrInterfaceType(null, "Object"); // raw List
            } else {
                context.warn(loop, "Cannot determine the element type of '" + bound.name() + "'; index loop left unchanged.");
                return;
            }
        }
        if (elementType == null) {
            if (context.targetVersion() >= 10) {
                elementType = new VarType();
            } else {
                context.warn(loop, "Element type is a wildcard; use Java 11+ so the loop variable can be inferred with 'var', left unchanged.");
                return;
            }
        }

        // The loop variable or the iterated variable must not be modified inside the body
        if (isReassigned(loop.getBody(), indexName) || isReassigned(loop.getBody(), bound.name())) {
            context.warn(loop, "Loop index or iterated variable is reassigned inside the loop; left unchanged.");
            return;
        }
        if (bound.kind() == Kind.LIST && mutatesCollection(loop.getBody(), bound.name())) {
            context.warn(loop, "Collection '" + bound.name() + "' is modified inside the loop; an enhanced for loop could throw ConcurrentModificationException, left unchanged.");
            return;
        }

        // Every use of the index must be an element read
        List<Node> accesses = new ArrayList<>();
        for (NameExpr nameExpr : loop.getBody().findAll(NameExpr.class)) {
            if (!nameExpr.getNameAsString().equals(indexName)) {
                continue;
            }
            Node access = bound.kind() == Kind.ARRAY
                    ? arrayAccess(nameExpr, bound.name())
                    : listGetCall(nameExpr, bound.name());
            if (access == null) {
                context.warn(loop, "Loop index '" + indexName + "' is used for more than reading elements; left unchanged.");
                return;
            }
            if (isWriteTarget(access)) {
                context.warn(loop, "Loop modifies elements through '" + indexName + "'; an enhanced for loop variable would only update a copy, left unchanged.");
                return;
            }
            accesses.add(access);
        }

        Node nameScope = loop.findAncestor(MethodDeclaration.class).map(m -> (Node) m).orElse(loop);
        String loopVar = AstUtils.freshName("item", nameScope);

        for (Node access : accesses) {
            access.replace(new NameExpr(loopVar));
        }
        ForEachStmt forEach = new ForEachStmt();
        forEach.setVariable(new VariableDeclarationExpr(new VariableDeclarator(elementType.clone(), loopVar)));
        forEach.setIterable(new NameExpr(bound.name()));
        forEach.setBody(loop.getBody().clone());
        AstUtils.replace(loop, forEach);
        context.change(loop, "Replaced index-based loop over '" + bound.name() + "' with enhanced for-each ('" + loopVar + "')");
    }

    private Bound parseBound(Expression expression) {
        if (expression instanceof FieldAccessExpr fa && fa.getNameAsString().equals("length")
                && fa.getScope() instanceof NameExpr scope) {
            return new Bound(Kind.ARRAY, scope.getNameAsString());
        }
        if (expression instanceof MethodCallExpr call && call.getNameAsString().equals("size")
                && call.getArguments().isEmpty() && call.getTypeArguments().isEmpty()
                && call.getScope().orElse(null) instanceof NameExpr scope) {
            return new Bound(Kind.LIST, scope.getNameAsString());
        }
        return null;
    }

    private boolean isIncrement(Expression update, String indexName) {
        if (update instanceof UnaryExpr unary
                && (unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT)
                && unary.getExpression() instanceof NameExpr ne) {
            return ne.getNameAsString().equals(indexName);
        }
        return false;
    }

    private Node arrayAccess(NameExpr indexName, String arrayName) {
        Node parent = indexName.getParentNode().orElse(null);
        if (parent instanceof ArrayAccessExpr access && access.getIndex() == indexName
                && access.getName() instanceof NameExpr scope && scope.getNameAsString().equals(arrayName)) {
            return access;
        }
        return null;
    }

    private Node listGetCall(NameExpr indexName, String listName) {
        Node parent = indexName.getParentNode().orElse(null);
        if (parent instanceof MethodCallExpr call && call.getNameAsString().equals("get")
                && call.getArguments().size() == 1 && call.getArguments().get(0) == indexName
                && call.getTypeArguments().isEmpty()
                && call.getScope().orElse(null) instanceof NameExpr scope && scope.getNameAsString().equals(listName)) {
            return call;
        }
        return null;
    }

    private boolean isWriteTarget(Node access) {
        Node parent = access.getParentNode().orElse(null);
        if (parent instanceof AssignExpr assign && assign.getTarget() == access) {
            return true;
        }
        return parent instanceof UnaryExpr unary && unary.getExpression() == access
                && (unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT
                || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT);
    }

    private boolean isReassigned(Node body, String name) {
        for (AssignExpr assign : body.findAll(AssignExpr.class)) {
            if (assign.getTarget() instanceof NameExpr ne && ne.getNameAsString().equals(name)) {
                return true;
            }
        }
        for (UnaryExpr unary : body.findAll(UnaryExpr.class)) {
            if (unary.getExpression() instanceof NameExpr ne && ne.getNameAsString().equals(name)
                    && (unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT)) {
                return true;
            }
        }
        return false;
    }

    private boolean mutatesCollection(Node body, String name) {
        for (MethodCallExpr call : body.findAll(MethodCallExpr.class)) {
            if (call.getScope().orElse(null) instanceof NameExpr scope && scope.getNameAsString().equals(name)
                    && COLLECTION_MUTATORS.contains(call.getNameAsString())) {
                return true;
            }
        }
        for (MethodReferenceExpr ref : body.findAll(MethodReferenceExpr.class)) {
            if (ref.getScope() instanceof NameExpr scope && scope.getNameAsString().equals(name)
                    && COLLECTION_MUTATORS.contains(ref.getIdentifier())) {
                return true;
            }
        }
        return false;
    }
}
