package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.ArrayCreationExpr;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.ClassExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.PrimitiveType;
import com.github.javaparser.ast.type.Type;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Rule - console output and input are expressed with the {@code java.lang.IO}
 * facade introduced in Java 25 (JEP 512):
 * <ul>
 *   <li>{@code System.out.println(x)} / {@code print(x)} become
 *       {@code IO.println(x)} / {@code IO.print(x)},</li>
 *   <li>{@code new Scanner(System.in).nextLine()} and
 *       {@code new BufferedReader(new InputStreamReader(System.in)).readLine()}
 *       become {@code IO.readln()}, and a directly preceding
 *       {@code System.out.print("prompt")} is folded into
 *       {@code IO.readln("prompt")}.</li>
 * </ul>
 * {@code System.err} and {@code printf}/{@code format} calls are left
 * unchanged with a warning. A print call is only rewritten when its argument is
 * provably not a {@code char[]} (the one type where {@code PrintStream} and
 * {@code IO.println(Object)} print different text).
 */
public class IoMethodsRule implements Rule {

    /**
     * Methods that always produce a {@code String} when invoked on a
     * {@code String} receiver (or statically on {@code String}). Used only
     * when the method is not declared in the same file.
     */
    private static final Set<String> STRING_RESULT_METHODS = Set.of(
            "formatted", "strip", "trim", "toLowerCase", "toUpperCase", "substring",
            "subSequence", "concat", "replace", "replaceAll", "repeat", "indent",
            "translateEscapes", "join", "valueOf", "copyValueOf");

    private static final Set<String> FACTORY_METHODS = Set.of("of", "copyOf", "asList");

    private static final Set<String> FACTORY_SCOPES = Set.of("List", "Set", "Collection", "Arrays");

    @Override
    public String id() {
        return "io-methods";
    }

    @Override
    public String name() {
        return "Console I/O (IO.println / IO.readln)";
    }

    @Override
    public int order() {
        return 175;
    }

    @Override
    public int minVersion() {
        return 25;
    }

    @Override
    public String description() {
        return "Uses the Java 25 java.lang.IO facade: System.out.println/print become IO.println/print and console reads become IO.readln (optionally with a prompt).";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        mergePromptsIntoReads(context, cu);
        convertPrintCalls(context, cu);
        warnAboutUnsupportedCalls(context, cu);
    }

    // ------------------------------------------------------------------
    // readln
    // ------------------------------------------------------------------

    private void mergePromptsIntoReads(RuleContext context, CompilationUnit cu) {
        for (MethodCallExpr call : new ArrayList<>(cu.findAll(MethodCallExpr.class))) {
            if (!isStdinRead(call)) {
                continue;
            }
            Optional<ExpressionStmt> statement = call.findAncestor(ExpressionStmt.class);
            if (statement.isEmpty()) {
                continue;
            }
            long reads = statement.get().findAll(MethodCallExpr.class).stream().filter(this::isStdinRead).count();
            if (reads != 1) {
                continue;
            }
            Node parent = statement.get().getParentNode().orElse(null);
            if (!(parent instanceof BlockStmt block)) {
                continue;
            }
            int index = block.getStatements().indexOf(statement.get());
            String prompt = index > 0 ? promptLiteral(block.getStatement(index - 1)) : null;
            String text = prompt == null ? "IO.readln()" : "IO.readln(" + prompt + ")";
            Optional<Expression> parsed = RuleSupport.parseExpression(text);
            if (parsed.isEmpty()) {
                continue;
            }
            context.change(call, prompt == null
                    ? "Replaced console read with 'IO.readln()'"
                    : "Replaced console prompt and read with 'IO.readln(prompt)'");
            AstUtils.replace(call, parsed.get());
            if (prompt != null) {
                block.getStatements().remove(index - 1);
            }
        }
    }

    /** The prompt of a preceding {@code System.out.print("...")} / {@code IO.print("...")} statement. */
    private String promptLiteral(Statement statement) {
        if (!(statement instanceof ExpressionStmt expressionStmt)) {
            return null;
        }
        if (!(expressionStmt.getExpression() instanceof MethodCallExpr call)) {
            return null;
        }
        if (!call.getNameAsString().equals("print") || call.getArguments().size() != 1) {
            return null;
        }
        boolean out = isSystemOut(call.getScope()) || isIo(call.getScope());
        if (!out) {
            return null;
        }
        Expression argument = call.getArgument(0);
        if (argument instanceof StringLiteralExpr || argument instanceof TextBlockLiteralExpr) {
            return argument.toString();
        }
        return null;
    }

    private boolean isStdinRead(MethodCallExpr call) {
        if (!call.getArguments().isEmpty() || call.getScope().isEmpty()) {
            return false;
        }
        if (!(call.getScope().get() instanceof ObjectCreationExpr creation)) {
            return false;
        }
        if (call.getNameAsString().equals("nextLine")) {
            return creation.getType().getNameAsString().equals("Scanner")
                    && creation.getArguments().size() == 1
                    && isSystemIn(creation.getArgument(0));
        }
        if (call.getNameAsString().equals("readLine")) {
            if (!creation.getType().getNameAsString().equals("BufferedReader")
                    || creation.getArguments().size() != 1
                    || !(creation.getArgument(0) instanceof ObjectCreationExpr inner)) {
                return false;
            }
            return inner.getType().getNameAsString().equals("InputStreamReader")
                    && inner.getArguments().size() == 1
                    && isSystemIn(inner.getArgument(0));
        }
        return false;
    }

    private boolean isSystemIn(Expression expression) {
        return expression instanceof FieldAccessExpr access
                && access.getNameAsString().equals("in")
                && access.getScope() instanceof NameExpr scope
                && scope.getNameAsString().equals("System");
    }

    // ------------------------------------------------------------------
    // println / print
    // ------------------------------------------------------------------

    private void convertPrintCalls(RuleContext context, CompilationUnit cu) {
        for (MethodCallExpr call : new ArrayList<>(cu.findAll(MethodCallExpr.class))) {
            String method = call.getNameAsString();
            if (!method.equals("println") && !method.equals("print")) {
                continue;
            }
            if (!isSystemOut(call.getScope()) || call.getArguments().size() > 1) {
                continue;
            }
            if (call.getArguments().size() == 1 && !isProvablyNotCharArray(call.getArgument(0))) {
                continue;
            }
            String argument = call.getArguments().isEmpty() ? "" : call.getArgument(0).toString();
            Optional<Expression> parsed = RuleSupport.parseExpression("IO." + method + "(" + argument + ")");
            if (parsed.isEmpty()) {
                continue;
            }
            context.change(call, "Replaced 'System.out." + method + "(...)' with 'IO." + method + "(...)'");
            AstUtils.replace(call, parsed.get());
        }
    }

    /**
     * True when the expression's static type is provably not {@code char[]}.
     * {@code PrintStream} has a dedicated {@code println(char[])} overload that
     * prints the characters, while {@code IO.println(Object)} prints the array
     * identity, so {@code char[]} arguments must be left alone.
     */
    private boolean isProvablyNotCharArray(Expression argument) {
        if (argument instanceof StringLiteralExpr || argument instanceof TextBlockLiteralExpr
                || argument instanceof CharLiteralExpr || argument instanceof IntegerLiteralExpr
                || argument instanceof LongLiteralExpr || argument instanceof DoubleLiteralExpr
                || argument instanceof BooleanLiteralExpr || argument instanceof NullLiteralExpr) {
            return true;
        }
        if (argument instanceof EnclosedExpr enclosed) {
            return isProvablyNotCharArray(enclosed.getInner());
        }
        // Binary + yields String or a number; every other operator yields a primitive.
        if (argument instanceof BinaryExpr || argument instanceof UnaryExpr) {
            return true;
        }
        if (argument instanceof InstanceOfExpr || argument instanceof LambdaExpr
                || argument instanceof MethodReferenceExpr || argument instanceof ThisExpr
                || argument instanceof SuperExpr || argument instanceof ClassExpr) {
            return true;
        }
        if (argument instanceof ObjectCreationExpr) {
            return true;
        }
        if (argument instanceof ArrayCreationExpr arrayCreation) {
            return !isCharArray(arrayCreation.getElementType());
        }
        if (argument instanceof CastExpr cast) {
            return !isCharArray(cast.getType());
        }
        if (argument instanceof ConditionalExpr conditional) {
            return isProvablyNotCharArray(conditional.getThenExpr())
                    && isProvablyNotCharArray(conditional.getElseExpr());
        }
        if (argument instanceof AssignExpr assign) {
            return isProvablyNotCharArray(assign.getValue());
        }
        if (argument instanceof NameExpr name) {
            Optional<Type> type = AstUtils.resolveVariableType(name, name.getNameAsString());
            return type.isPresent() && !isCharArray(type.get());
        }
        if (argument instanceof MethodCallExpr call) {
            return isProvablyNotCharArrayCall(call);
        }
        if (argument instanceof FieldAccessExpr field
                && (field.getScope().isThisExpr() || field.getScope().isSuperExpr())) {
            Optional<Type> type = AstUtils.resolveVariableType(field, field.getNameAsString());
            return type.isPresent() && !isCharArray(type.get());
        }
        return false;
    }

    /**
     * A method call is safe when every same-name, same-arity method declared in
     * this file returns a non-{@code char[]} type, or — when the method is not
     * declared here — when it is a well-known {@code String} producer invoked
     * on a provably {@code String} receiver. {@code toString()} always returns
     * {@code String} regardless of receiver.
     */
    private boolean isProvablyNotCharArrayCall(MethodCallExpr call) {
        String name = call.getNameAsString();
        List<MethodDeclaration> matches = declaredMethods(call);
        if (!matches.isEmpty()) {
            return matches.stream().allMatch(m -> !isCharArray(m.getType()));
        }
        if (name.equals("toString")) {
            return true;
        }
        return STRING_RESULT_METHODS.contains(name)
                && call.getScope().map(this::isProvablyString).orElse(false);
    }

    /** Same-name, same-arity methods declared anywhere in this compilation unit. */
    private List<MethodDeclaration> declaredMethods(MethodCallExpr call) {
        CompilationUnit cu = call.findAncestor(CompilationUnit.class).orElse(null);
        if (cu == null) {
            return List.of();
        }
        return cu.findAll(MethodDeclaration.class).stream()
                .filter(m -> m.getNameAsString().equals(call.getNameAsString())
                        && m.getParameters().size() == call.getArguments().size())
                .toList();
    }

    /** True when the expression is provably of type {@code String}. */
    private boolean isProvablyString(Expression expression) {
        if (expression instanceof StringLiteralExpr || expression instanceof TextBlockLiteralExpr) {
            return true;
        }
        if (expression instanceof NameExpr name) {
            if (name.getNameAsString().equals("String")) {
                return true;
            }
            Optional<Type> type = AstUtils.resolveVariableType(name, name.getNameAsString());
            if (type.isEmpty()) {
                return false;
            }
            if (AstUtils.isStringType(type.get())) {
                return true;
            }
            return type.get().isVarType() && isStringVar(name);
        }
        if (expression instanceof MethodCallExpr call) {
            List<MethodDeclaration> matches = declaredMethods(call);
            if (!matches.isEmpty()) {
                return matches.stream().allMatch(m -> AstUtils.isStringType(m.getType()));
            }
            String name = call.getNameAsString();
            if (name.equals("toString")) {
                return true;
            }
            return STRING_RESULT_METHODS.contains(name)
                    && call.getScope().map(this::isProvablyString).orElse(false);
        }
        if (expression instanceof FieldAccessExpr field
                && (field.getScope().isThisExpr() || field.getScope().isSuperExpr())) {
            return AstUtils.resolveVariableType(field, field.getNameAsString())
                    .map(AstUtils::isStringType)
                    .orElse(false);
        }
        return false;
    }

    /**
     * For a {@code var} local, proves String-ness from the initializer
     * expression (or, for a for-each variable, the iterable's element type).
     */
    private boolean isStringVar(NameExpr name) {
        Node child = name;
        Node current = name.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof BlockStmt block) {
                for (Statement st : block.getStatements()) {
                    if (st == child) {
                        break;
                    }
                    Optional<Expression> init = varInitializerIn(st, name.getNameAsString());
                    if (init.isPresent()) {
                        return isProvablyString(init.get());
                    }
                }
            } else if (current instanceof ForStmt forStmt) {
                for (Expression e : forStmt.getInitialization()) {
                    Optional<Expression> init = varInitializerIn(e, name.getNameAsString());
                    if (init.isPresent()) {
                        return isProvablyString(init.get());
                    }
                }
            } else if (current instanceof TryStmt tryStmt) {
                for (Expression e : tryStmt.getResources()) {
                    Optional<Expression> init = varInitializerIn(e, name.getNameAsString());
                    if (init.isPresent()) {
                        return isProvablyString(init.get());
                    }
                }
            } else if (current instanceof ForEachStmt forEach
                    && AstUtils.declares(forEach.getVariable(), name.getNameAsString())) {
                return isStringIterable(forEach.getIterable());
            }
            child = current;
            current = current.getParentNode().orElse(null);
        }
        return false;
    }

    /** True when iterating {@code iterable} yields String elements. */
    private boolean isStringIterable(Expression iterable) {
        if (iterable instanceof NameExpr it) {
            Optional<Type> iterableType = AstUtils.resolveVariableType(it, it.getNameAsString());
            return iterableType.flatMap(AstUtils::iterableElementType)
                    .map(AstUtils::isStringType)
                    .orElse(false);
        }
        // List.of("a", ...), Set.of(...), Arrays.asList(...) etc.: the element
        // type is String when every argument is provably a String.
        if (iterable instanceof MethodCallExpr call
                && FACTORY_METHODS.contains(call.getNameAsString())
                && !call.getArguments().isEmpty()) {
            boolean knownFactory = call.getScope()
                    .map(IoMethodsRule::scopeSimpleName)
                    .map(FACTORY_SCOPES::contains)
                    .orElse(false);
            return knownFactory && call.getArguments().stream().allMatch(this::isProvablyString);
        }
        return false;
    }

    /** Rightmost segment of a scope: {@code List} for both {@code List} and {@code java.util.List}. */
    private static String scopeSimpleName(Expression scope) {
        if (scope instanceof NameExpr name) {
            return name.getNameAsString();
        }
        if (scope instanceof FieldAccessExpr field) {
            return field.getNameAsString();
        }
        return "";
    }

    private Optional<Expression> varInitializerIn(Node node, String name) {
        if (node instanceof VariableDeclarationExpr vde) {
            return vde.getVariables().stream()
                    .filter(v -> v.getNameAsString().equals(name))
                    .findFirst()
                    .flatMap(VariableDeclarator::getInitializer);
        }
        if (node instanceof ExpressionStmt es) {
            return varInitializerIn(es.getExpression(), name);
        }
        return Optional.empty();
    }

    private boolean isCharArray(Type type) {
        return type instanceof ArrayType array
                && array.getComponentType() instanceof PrimitiveType primitive
                && primitive.getType() == PrimitiveType.Primitive.CHAR;
    }

    // ------------------------------------------------------------------
    // Unsupported calls
    // ------------------------------------------------------------------

    private void warnAboutUnsupportedCalls(RuleContext context, CompilationUnit cu) {
        for (MethodCallExpr call : cu.findAll(MethodCallExpr.class)) {
            String method = call.getNameAsString();
            if (isSystemOut(call.getScope()) && (method.equals("printf") || method.equals("format"))) {
                context.warn(call, "System.out." + method + "(...) was left unchanged: IO has no printf equivalent.");
            } else if (isSystemErr(call.getScope())) {
                context.warn(call, "System.err output was left unchanged: IO only writes to standard output.");
            }
        }
    }

    private boolean isSystemOut(Optional<Expression> scope) {
        return scope.isPresent() && isFieldAccess(scope.get(), "out");
    }

    private boolean isSystemErr(Optional<Expression> scope) {
        return scope.isPresent() && isFieldAccess(scope.get(), "err");
    }

    private boolean isFieldAccess(Expression expression, String field) {
        return expression instanceof FieldAccessExpr access
                && access.getNameAsString().equals(field)
                && access.getScope() instanceof NameExpr name
                && name.getNameAsString().equals("System");
    }

    private boolean isIo(Optional<Expression> scope) {
        return scope.isPresent() && scope.get() instanceof NameExpr name
                && name.getNameAsString().equals("IO");
    }
}
