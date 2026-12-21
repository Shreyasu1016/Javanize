package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.expr.ArrayCreationExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Rule 13 - {@code Collections.unmodifiableList(Arrays.asList(...))} and
 * friends become the immutable collection factory methods {@code List.of},
 * {@code Set.of} and {@code Map.of} / {@code Map.ofEntries}.
 * <p>
 * The factory methods reject nulls (and duplicate set elements / map keys), so a
 * rewrite only happens when every argument is provably non-null and, for sets and
 * maps, when keys are compile-time constants that are provably distinct.
 */
public class CollectionFactoryRule implements Rule {

    private static final int MAP_OF_MAX_PAIRS = 10;

    @Override
    public String id() {
        return "collection-factory";
    }

    @Override
    public String name() {
        return "Immutable collection factories (List.of / Set.of / Map.of)";
    }

    @Override
    public int order() {
        return 70;
    }

    @Override
    public int minVersion() {
        return 9;
    }

    @Override
    public String description() {
        return "Replaces Collections.unmodifiableList/Set/Map wrappers and Collections.empty*/singleton* calls with List.of, Set.of, Map.of or Map.ofEntries.";
    }

    @Override
    public void apply(RuleContext context) {
        List<MethodCallExpr> calls = new ArrayList<>(context.compilationUnit().findAll(MethodCallExpr.class));
        for (int i = calls.size() - 1; i >= 0; i--) {
            MethodCallExpr call = calls.get(i);
            if (call.getScope().orElse(null) instanceof NameExpr scope && scope.getNameAsString().equals("Collections")) {
                tryConvert(context, call);
            }
        }
    }

    private void tryConvert(RuleContext context, MethodCallExpr call) {
        String name = call.getNameAsString();
        if (call.getTypeArguments().isPresent()) {
            return;
        }
        switch (name) {
            case "emptyList" -> replace(context, call, "List", "of", List.of());
            case "emptySet" -> replace(context, call, "Set", "of", List.of());
            case "emptyMap" -> replace(context, call, "Map", "of", List.of());
            case "singletonList" -> {
                if (call.getArguments().size() == 1) {
                    single(context, call, "List", "singletonList");
                }
            }
            case "singleton" -> {
                if (call.getArguments().size() == 1) {
                    single(context, call, "Set", "singleton");
                }
            }
            case "singletonMap" -> {
                if (call.getArguments().size() == 2) {
                    convertSingletonMap(context, call);
                }
            }
            case "unmodifiableList" -> {
                if (call.getArguments().size() == 1) {
                    convertUnmodifiableList(context, call, call.getArgument(0));
                }
            }
            case "unmodifiableSet" -> {
                if (call.getArguments().size() == 1) {
                    convertUnmodifiableSet(context, call, call.getArgument(0));
                }
            }
            case "unmodifiableMap" -> {
                if (call.getArguments().size() == 1) {
                    convertUnmodifiableMap(context, call, call.getArgument(0));
                }
            }
            default -> {
                // not a factory method handled by this rule
            }
        }
    }

    // ------------------------------------------------------------------
    // Collections.empty*/singleton*
    // ------------------------------------------------------------------

    private void replace(RuleContext context, MethodCallExpr call, String type, String factory, List<String> args) {
        if (!call.getArguments().isEmpty()) {
            return;
        }
        String simple = RuleSupport.ensureImport(context.compilationUnit(), "java.util." + type);
        emit(context, call, simple + "." + factory + "()", "Replaced Collections." + call.getNameAsString() + "() with " + simple + "." + factory + "()");
    }

    private void single(RuleContext context, MethodCallExpr call, String type, String oldName) {
        Expression arg = call.getArgument(0);
        if (!isProvablyNonNull(arg)) {
            context.warn(call, "Argument is not provably non-null; Collections." + oldName + "(...) rejects nulls differently from " + type + ".of(...), left unchanged.");
            return;
        }
        String simple = RuleSupport.ensureImport(context.compilationUnit(), "java.util." + type);
        emit(context, call, simple + ".of(" + RuleSupport.source(arg) + ")",
                "Replaced Collections." + oldName + "(...) with " + simple + ".of(...)");
    }

    private void convertSingletonMap(RuleContext context, MethodCallExpr call) {
        Expression key = call.getArgument(0);
        Expression value = call.getArgument(1);
        if (!isProvablyNonNull(key) || !isProvablyNonNull(value)) {
            context.warn(call, "Argument is not provably non-null; Collections.singletonMap(...) left unchanged.");
            return;
        }
        String map = RuleSupport.ensureImport(context.compilationUnit(), "java.util.Map");
        emit(context, call, map + ".of(" + RuleSupport.source(key) + ", " + RuleSupport.source(value) + ")",
                "Replaced Collections.singletonMap(...) with " + map + ".of(...)");
    }

    // ------------------------------------------------------------------
    // Collections.unmodifiableList(Arrays.asList(...))
    // ------------------------------------------------------------------

    private void convertUnmodifiableList(RuleContext context, MethodCallExpr call, Expression argument) {
        Expression source = unwrapCopyConstructor(argument, "ArrayList", "LinkedList");
        if (source == null) {
            return;
        }
        if (!(source instanceof MethodCallExpr asList) || !isArraysAsList(asList)) {
            return;
        }
        List<Expression> elements = asList.getArguments();
        for (Expression element : elements) {
            if (!isProvablyNonNull(element)) {
                context.warn(call, "An element is not provably non-null; Arrays.asList permits nulls but List.of does not, left unchanged.");
                return;
            }
        }
        String list = RuleSupport.ensureImport(context.compilationUnit(), "java.util.List");
        emit(context, call, list + ".of(" + sources(elements) + ")",
                "Replaced Collections.unmodifiableList(Arrays.asList(...)) with " + list + ".of(...)");
    }

    // ------------------------------------------------------------------
    // Collections.unmodifiableSet(new HashSet<>(Arrays.asList(...)))
    // ------------------------------------------------------------------

    private void convertUnmodifiableSet(RuleContext context, MethodCallExpr call, Expression argument) {
        if (argument instanceof ObjectCreationExpr creation && isCollectionCopyOf(creation, "LinkedHashSet", "TreeSet", "EnumSet")) {
            context.warn(call, "The backing set has a meaningful iteration order or comparator; Set.of has unspecified ordering, left unchanged.");
            return;
        }
        if (argument instanceof ObjectCreationExpr creation && isCollectionCopyOf(creation, "HashSet")) {
            Expression copyArg = creation.getArgument(0);
            if (!(copyArg instanceof MethodCallExpr asList) || !isArraysAsList(asList)) {
                return;
            }
            List<Expression> elements = asList.getArguments();
            if (elements.isEmpty()) {
                return;
            }
            if (!checkSetElements(context, call, elements, "Collections.unmodifiableSet(new HashSet<>(...))")) {
                return;
            }
            String set = RuleSupport.ensureImport(context.compilationUnit(), "java.util.Set");
            emit(context, call, set + ".of(" + sources(elements) + ")",
                    "Replaced Collections.unmodifiableSet(new HashSet<>(Arrays.asList(...))) with " + set + ".of(...)");
        }
    }

    // ------------------------------------------------------------------
    // Collections.unmodifiableMap(new HashMap<>() {{ put(k, v); ... }})
    // ------------------------------------------------------------------

    private void convertUnmodifiableMap(RuleContext context, MethodCallExpr call, Expression argument) {
        if (!(argument instanceof ObjectCreationExpr creation) || creation.getAnonymousClassBody().isEmpty()) {
            return;
        }
        if (!(creation.getType() instanceof ClassOrInterfaceType type)) {
            return;
        }
        String createdName = AstUtils.dottedName(type);
        if (createdName.equals("LinkedHashMap") || createdName.equals("TreeMap") || createdName.equals("ConcurrentHashMap")) {
            context.warn(call, "The backing map ('" + createdName + "') has a meaningful iteration order; Map.of has unspecified ordering, left unchanged.");
            return;
        }
        if (!createdName.equals("HashMap")) {
            return;
        }
        if (!creation.getArguments().isEmpty()) {
            return;
        }
        List<Expression> keys = new ArrayList<>();
        List<Expression> values = new ArrayList<>();
        for (BodyDeclaration<?> member : creation.getAnonymousClassBody().get()) {
            if (member instanceof InitializerDeclaration init && !init.isStatic()) {
                for (Statement st : init.getBody().getStatements()) {
                    if (!(st instanceof ExpressionStmt es) || !(es.getExpression() instanceof MethodCallExpr put)
                            || !put.getNameAsString().equals("put") || put.getScope().isPresent()
                            || put.getArguments().size() != 2 || put.getTypeArguments().isPresent()) {
                        return;
                    }
                    keys.add(put.getArgument(0));
                    values.add(put.getArgument(1));
                }
            } else if (member instanceof InitializerDeclaration init && init.isStatic()) {
                return;
            } else {
                return; // fields or methods in the double-brace initializer
            }
        }
        if (keys.isEmpty()) {
            return;
        }
        for (Expression value : values) {
            if (!isProvablyNonNull(value)) {
                context.warn(call, "A map value is not provably non-null; HashMap permits nulls but Map.of does not, left unchanged.");
                return;
            }
        }
        if (!checkDistinctConstants(context, call, keys, "map keys")) {
            return;
        }
        String map = RuleSupport.ensureImport(context.compilationUnit(), "java.util.Map");
        StringBuilder sb = new StringBuilder();
        if (keys.size() <= MAP_OF_MAX_PAIRS) {
            sb.append(map).append(".of(");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(RuleSupport.source(keys.get(i))).append(", ").append(RuleSupport.source(values.get(i)));
            }
            sb.append(')');
        } else {
            sb.append(map).append(".ofEntries(");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(map).append(".entry(").append(RuleSupport.source(keys.get(i))).append(", ")
                        .append(RuleSupport.source(values.get(i))).append(')');
            }
            sb.append(')');
        }
        emit(context, call, sb.toString(), "Replaced Collections.unmodifiableMap(new HashMap<>() {{ put(...); }}) with "
                + map + (keys.size() <= MAP_OF_MAX_PAIRS ? ".of(...)" : ".ofEntries(...)"));
    }

    // ------------------------------------------------------------------
    // Shared checks and helpers
    // ------------------------------------------------------------------

    private boolean checkSetElements(RuleContext context, MethodCallExpr call, List<Expression> elements, String pattern) {
        for (Expression element : elements) {
            if (!isProvablyNonNull(element)) {
                context.warn(call, "An element is not provably non-null; " + pattern + " permits nulls but Set.of does not, left unchanged.");
                return false;
            }
        }
        return checkDistinctConstants(context, call, elements, "set elements");
    }

    private boolean checkDistinctConstants(RuleContext context, MethodCallExpr call, List<Expression> elements, String what) {
        Set<String> seen = new HashSet<>();
        for (Expression element : elements) {
            String key = constantKey(element);
            if (key == null) {
                context.warn(call, "The " + what + " are not all compile-time constants, so duplicate detection is impossible (Set.of/Map.of reject duplicates); left unchanged.");
                return false;
            }
            if (!seen.add(key)) {
                context.warn(call, "The " + what + " contain a duplicate constant, which Set.of/Map.of would reject at runtime; left unchanged.");
                return false;
            }
        }
        return true;
    }

    /** Unwraps {@code new ArrayList<>(x)} / {@code new LinkedList<>(x)} and returns x, else the expression itself. */
    private Expression unwrapCopyConstructor(Expression argument, String... allowed) {
        if (!(argument instanceof ObjectCreationExpr creation)) {
            return argument;
        }
        for (String name : allowed) {
            if (isCollectionCopyOf(creation, name)) {
                return creation.getArgument(0);
            }
        }
        return null;
    }

    private boolean isCollectionCopyOf(ObjectCreationExpr creation, String... names) {
        if (creation.getAnonymousClassBody().isPresent() || creation.getArguments().size() != 1) {
            return false;
        }
        if (!(creation.getType() instanceof ClassOrInterfaceType type)) {
            return false;
        }
        String createdName = AstUtils.dottedName(type);
        for (String name : names) {
            if (createdName.equals(name) || createdName.equals("java.util." + name)) {
                return true;
            }
        }
        return false;
    }

    private boolean isArraysAsList(MethodCallExpr call) {
        return call.getNameAsString().equals("asList")
                && call.getScope().orElse(null) instanceof NameExpr scope
                && (scope.getNameAsString().equals("Arrays") || scope.getNameAsString().equals("java.util.Arrays"))
                && call.getTypeArguments().isEmpty();
    }

    private String sources(List<Expression> expressions) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < expressions.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(RuleSupport.source(expressions.get(i)));
        }
        return sb.toString();
    }

    private void emit(RuleContext context, MethodCallExpr call, String replacementText, String description) {
        Optional<Expression> parsed = RuleSupport.parseExpression(replacementText);
        if (parsed.isEmpty()) {
            return;
        }
        AstUtils.replace(call, parsed.get());
        context.change(call, description);
    }

    /** True when the expression can never evaluate to null and has no side effects. */
    private boolean isProvablyNonNull(Expression expression) {
        if (expression instanceof EnclosedExpr enclosed) {
            return isProvablyNonNull(enclosed.getInner());
        }
        if (expression instanceof UnaryExpr unary && (unary.getOperator() == UnaryExpr.Operator.MINUS
                || unary.getOperator() == UnaryExpr.Operator.PLUS)) {
            return isProvablyNonNull(unary.getExpression());
        }
        return expression instanceof StringLiteralExpr
                || expression instanceof TextBlockLiteralExpr
                || expression instanceof IntegerLiteralExpr
                || expression instanceof LongLiteralExpr
                || expression instanceof DoubleLiteralExpr
                || expression instanceof BooleanLiteralExpr
                || expression instanceof CharLiteralExpr
                || expression instanceof ClassExpr
                || expression instanceof ObjectCreationExpr
                || expression instanceof ArrayCreationExpr
                || expression instanceof LambdaExpr;
    }

    /**
     * A canonical key for compile-time constants, so two elements can be compared
     * for equality, or null when the expression is not a recognized constant.
     */
    private String constantKey(Expression expression) {
        if (expression instanceof EnclosedExpr enclosed) {
            return constantKey(enclosed.getInner());
        }
        if (expression instanceof StringLiteralExpr s) {
            return "S:" + s.asString();
        }
        if (expression instanceof TextBlockLiteralExpr t) {
            return "S:" + t.asString();
        }
        if (expression instanceof IntegerLiteralExpr i) {
            return "I:" + normalizeInteger(i.getValue());
        }
        if (expression instanceof LongLiteralExpr l) {
            return "L:" + normalizeInteger(l.getValue());
        }
        if (expression instanceof DoubleLiteralExpr d) {
            return "D:" + normalizeDouble(d.getValue());
        }
        if (expression instanceof BooleanLiteralExpr b) {
            return "B:" + b.getValue();
        }
        if (expression instanceof CharLiteralExpr c) {
            return "C:" + c.asChar();
        }
        if (expression instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.MINUS) {
            Expression inner = unary.getExpression();
            String key = constantKey(inner);
            if (key != null && (key.startsWith("I:") || key.startsWith("L:") || key.startsWith("D:"))) {
                return key.substring(0, 2) + "-" + key.substring(2);
            }
            return null;
        }
        if (expression instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.PLUS) {
            String key = constantKey(unary.getExpression());
            if (key != null && (key.startsWith("I:") || key.startsWith("L:") || key.startsWith("D:"))) {
                return key;
            }
            return null;
        }
        if (expression instanceof NullLiteralExpr) {
            return "null";
        }
        return null;
    }

    private String normalizeInteger(String raw) {
        String v = raw.replace("_", "").toLowerCase();
        String unsigned = v.endsWith("l") ? v.substring(0, v.length() - 1) : v;
        try {
            if (unsigned.startsWith("0x")) {
                return Long.toUnsignedString(Long.parseUnsignedLong(unsigned.substring(2), 16));
            }
            if (unsigned.startsWith("0b")) {
                return Long.toUnsignedString(Long.parseUnsignedLong(unsigned.substring(2), 2));
            }
            if (unsigned.length() > 1 && unsigned.startsWith("0") && unsigned.chars().allMatch(ch -> ch >= '0' && ch <= '7')) {
                return Long.toUnsignedString(Long.parseUnsignedLong(unsigned.substring(1), 8));
            }
            return Long.toString(Long.parseLong(unsigned));
        } catch (NumberFormatException e) {
            return v;
        }
    }

    private String normalizeDouble(String raw) {
        String v = raw.replace("_", "").toLowerCase();
        if (v.endsWith("f") || v.endsWith("d")) {
            v = v.substring(0, v.length() - 1);
        }
        try {
            return Double.toString(Double.parseDouble(v));
        } catch (NumberFormatException e) {
            return v;
        }
    }
}
