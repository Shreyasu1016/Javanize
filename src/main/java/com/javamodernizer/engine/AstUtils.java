package com.javamodernizer.engine;

import com.github.javaparser.Position;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Stateless helpers shared by the transformation rules. Everything here works on
 * syntax only (no symbol solver), so every helper is deliberately conservative.
 */
public final class AstUtils {

    private AstUtils() {
    }

    /** A single abstract method descriptor. */
    public record SamInfo(String methodName, int parameterCount) {
    }

    private static final Map<String, SamInfo> KNOWN_FUNCTIONAL_INTERFACES = new LinkedHashMap<>();

    private static void sam(String simpleName, String method, int params) {
        KNOWN_FUNCTIONAL_INTERFACES.put(simpleName, new SamInfo(method, params));
    }

    static {
        sam("Runnable", "run", 0);
        sam("Callable", "call", 0);
        sam("Comparator", "compare", 2);
        sam("Comparable", "compareTo", 1);
        sam("PrivilegedAction", "run", 0);
        sam("PrivilegedExceptionAction", "run", 0);
        sam("ThreadFactory", "newThread", 1);
        sam("ActionListener", "actionPerformed", 1);
        sam("ItemListener", "itemStateChanged", 1);
        sam("FileFilter", "accept", 1);
        sam("FilenameFilter", "accept", 2);
        // java.util.function
        sam("Function", "apply", 1);
        sam("BiFunction", "apply", 2);
        sam("Supplier", "get", 0);
        sam("Consumer", "accept", 1);
        sam("BiConsumer", "accept", 2);
        sam("Predicate", "test", 1);
        sam("BiPredicate", "test", 2);
        sam("UnaryOperator", "apply", 1);
        sam("BinaryOperator", "apply", 2);
        sam("IntFunction", "apply", 1);
        sam("LongFunction", "apply", 1);
        sam("DoubleFunction", "apply", 1);
        sam("IntPredicate", "test", 1);
        sam("LongPredicate", "test", 1);
        sam("DoublePredicate", "test", 1);
        sam("IntConsumer", "accept", 1);
        sam("LongConsumer", "accept", 1);
        sam("DoubleConsumer", "accept", 1);
        sam("IntSupplier", "getAsInt", 0);
        sam("LongSupplier", "getAsLong", 0);
        sam("DoubleSupplier", "getAsDouble", 0);
        sam("BooleanSupplier", "getAsBoolean", 0);
        sam("IntUnaryOperator", "applyAsInt", 1);
        sam("LongUnaryOperator", "applyAsLong", 1);
        sam("DoubleUnaryOperator", "applyAsDouble", 1);
        sam("IntBinaryOperator", "applyAsInt", 2);
        sam("LongBinaryOperator", "applyAsLong", 2);
        sam("DoubleBinaryOperator", "applyAsDouble", 2);
        sam("ToIntFunction", "applyAsInt", 1);
        sam("ToLongFunction", "applyAsLong", 1);
        sam("ToDoubleFunction", "applyAsDouble", 1);
        sam("ToIntBiFunction", "applyAsInt", 2);
        sam("ToLongBiFunction", "applyAsLong", 2);
        sam("ToDoubleBiFunction", "applyAsDouble", 2);
        sam("ObjIntConsumer", "accept", 2);
        sam("ObjLongConsumer", "accept", 2);
        sam("ObjDoubleConsumer", "accept", 2);
    }

    private static final Set<String> COLLECTION_TYPES = Set.of(
            "Collection", "List", "ArrayList", "LinkedList", "Vector", "Stack", "CopyOnWriteArrayList",
            "Set", "HashSet", "LinkedHashSet", "TreeSet", "EnumSet", "SortedSet", "NavigableSet",
            "CopyOnWriteArraySet", "ConcurrentSkipListSet", "AbstractCollection", "AbstractList", "AbstractSet",
            "Queue", "Deque", "ArrayDeque", "PriorityQueue", "BlockingQueue", "LinkedBlockingQueue",
            "ArrayBlockingQueue", "ConcurrentLinkedQueue", "ConcurrentLinkedDeque", "Iterable");

    private static final Set<String> LIST_TYPES = Set.of(
            "List", "ArrayList", "LinkedList", "Vector", "Stack", "CopyOnWriteArrayList", "AbstractList");

    private static final Set<String> AUTO_CLOSEABLE_TYPES = Set.of(
            "AutoCloseable", "Closeable", "InputStream", "OutputStream", "Reader", "Writer",
            "BufferedInputStream", "BufferedOutputStream", "BufferedReader", "BufferedWriter",
            "FileInputStream", "FileOutputStream", "FileReader", "FileWriter", "RandomAccessFile",
            "DataInputStream", "DataOutputStream", "ObjectInputStream", "ObjectOutputStream",
            "PrintStream", "PrintWriter", "FilterInputStream", "FilterOutputStream", "FilterReader",
            "FilterWriter", "PushbackInputStream", "PushbackReader", "LineNumberReader", "SequenceInputStream",
            "StringReader", "StringWriter", "CharArrayReader", "CharArrayWriter", "ByteArrayInputStream",
            "ByteArrayOutputStream", "PipedInputStream", "PipedOutputStream", "PipedReader", "PipedWriter",
            "Scanner", "Formatter", "ZipFile", "ZipInputStream", "ZipOutputStream", "JarFile",
            "JarInputStream", "JarOutputStream", "GZIPInputStream", "GZIPOutputStream", "InflaterInputStream",
            "DeflaterOutputStream", "CheckedInputStream", "CheckedOutputStream", "Connection", "Statement",
            "PreparedStatement", "CallableStatement", "ResultSet", "Socket", "ServerSocket", "DatagramSocket",
            "URLConnection", "HttpURLConnection", "Channel", "FileChannel", "SocketChannel", "ServerSocketChannel",
            "DatagramChannel", "AsynchronousFileChannel", "SeekableByteChannel", "DirectoryStream", "WatchService",
            "Stream", "IntStream", "LongStream", "DoubleStream", "BaseStream", "FileSystem",
            "ImageInputStream", "ImageOutputStream");

    public static int line(Node node) {
        return node.getBegin().map(p -> p.line).orElse(0);
    }

    /**
     * Replaces {@code target} with {@code replacement} and carries the original source
     * range over so later rules can still report the original line number.
     */
    public static void replace(Node target, Node replacement) {
        target.getRange().ifPresent(replacement::setRange);
        if (replacement.getComment().isEmpty() && target.getComment().isPresent()) {
            replacement.setComment(target.getComment().get().clone());
        }
        target.replace(replacement);
    }

    /** Dotted name of a class/interface type without type arguments: {@code java.util.List<String> -> java.util.List}. */
    public static String dottedName(ClassOrInterfaceType type) {
        StringBuilder sb = new StringBuilder();
        ClassOrInterfaceType current = type;
        while (current != null) {
            sb.insert(0, current.getNameAsString());
            current = current.getScope().orElse(null);
            if (current != null) {
                sb.insert(0, '.');
            }
        }
        return sb.toString();
    }

    /** Simple (unqualified) name of a type. */
    public static String simpleName(Type type) {
        if (type instanceof ClassOrInterfaceType c) {
            return c.getNameAsString();
        }
        if (type instanceof ArrayType a) {
            return simpleName(a.getComponentType()) + "[]";
        }
        return type.asString();
    }

    /** True when the type is String or CharSequence (by name). */
    public static boolean isStringType(Type type) {
        if (type instanceof ClassOrInterfaceType c) {
            String n = dottedName(c);
            return n.equals("String") || n.equals("java.lang.String")
                    || n.equals("CharSequence") || n.equals("java.lang.CharSequence");
        }
        return false;
    }

    /** Type arguments as normalized strings, e.g. {@code [String, List<Integer>]}. */
    public static List<String> typeArgumentStrings(ClassOrInterfaceType type) {
        return type.getTypeArguments()
                .map(args -> args.stream().map(t -> t.asString().replaceAll("\\s+", " ").trim()).collect(Collectors.toList()))
                .orElse(List.of());
    }

    /** Structural equality of two types ignoring whitespace differences. */
    public static boolean sameTypeText(Type a, Type b) {
        return normalize(a.asString()).equals(normalize(b.asString()));
    }

    public static String normalize(String s) {
        return s.replaceAll("\\s+", "");
    }

    // ------------------------------------------------------------------
    // Functional interfaces
    // ------------------------------------------------------------------

    /** SAM info for a well-known JDK functional interface, keyed by simple name. */
    public static Optional<SamInfo> knownFunctionalInterface(String simpleName) {
        return Optional.ofNullable(KNOWN_FUNCTIONAL_INTERFACES.get(simpleName));
    }

    /**
     * Looks for an interface declared in the same compilation unit with exactly one
     * abstract method. Returns empty when the interface is unknown, extends something,
     * or has zero / multiple abstract methods.
     */
    public static Optional<SamInfo> functionalInterfaceInUnit(CompilationUnit cu, String simpleName) {
        for (TypeDeclaration<?> td : cu.findAll(TypeDeclaration.class)) {
            if (!td.getNameAsString().equals(simpleName)) {
                continue;
            }
            if (!(td instanceof ClassOrInterfaceDeclaration cid) || !cid.isInterface()) {
                return Optional.empty();
            }
            if (!cid.getExtendedTypes().isEmpty()) {
                return Optional.empty();
            }
            List<MethodDeclaration> abstractMethods = new ArrayList<>();
            for (MethodDeclaration md : cid.getMethods()) {
                if (md.isStatic() || md.isDefault() || md.isPrivate()) {
                    continue;
                }
                if (isObjectMethodSignature(md)) {
                    continue;
                }
                abstractMethods.add(md);
            }
            if (abstractMethods.size() == 1) {
                MethodDeclaration m = abstractMethods.get(0);
                return Optional.of(new SamInfo(m.getNameAsString(), m.getParameters().size()));
            }
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static boolean isObjectMethodSignature(MethodDeclaration md) {
        String name = md.getNameAsString();
        int params = md.getParameters().size();
        return (name.equals("equals") && params == 1)
                || (name.equals("hashCode") && params == 0)
                || (name.equals("toString") && params == 0);
    }

    // ------------------------------------------------------------------
    // Collections / AutoCloseable / String
    // ------------------------------------------------------------------

    public static boolean isKnownCollectionType(String simpleName) {
        return COLLECTION_TYPES.contains(simpleName);
    }

    public static boolean isKnownListType(String simpleName) {
        return LIST_TYPES.contains(simpleName);
    }

    public static boolean isKnownCollectionOrIterable(Type type) {
        return type instanceof ClassOrInterfaceType c && COLLECTION_TYPES.contains(c.getNameAsString());
    }

    public static boolean isKnownListType(Type type) {
        return type instanceof ClassOrInterfaceType c && LIST_TYPES.contains(c.getNameAsString());
    }

    public static boolean isKnownAutoCloseable(Type type, CompilationUnit cu) {
        if (!(type instanceof ClassOrInterfaceType c)) {
            return false;
        }
        if (AUTO_CLOSEABLE_TYPES.contains(c.getNameAsString())) {
            return true;
        }
        // User-defined classes in the same compilation unit
        for (TypeDeclaration<?> td : cu.findAll(TypeDeclaration.class)) {
            if (td.getNameAsString().equals(c.getNameAsString())) {
                if (td instanceof ClassOrInterfaceDeclaration cid) {
                    for (ClassOrInterfaceType impl : cid.getImplementedTypes()) {
                        if (AUTO_CLOSEABLE_TYPES.contains(impl.getNameAsString())) {
                            return true;
                        }
                    }
                    for (ClassOrInterfaceType ext : cid.getExtendedTypes()) {
                        if (AUTO_CLOSEABLE_TYPES.contains(ext.getNameAsString())) {
                            return true;
                        }
                    }
                }
                return false;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Variable type resolution (locals, parameters, fields in the same file)
    // ------------------------------------------------------------------

    /** Resolves the declared type of a variable visible from {@code from}, if declared in this file. */
    public static Optional<Type> resolveVariableType(Node from, String name) {
        Node child = from;
        Node current = from;
        while (current != null) {
            if (current instanceof BlockStmt block) {
                for (Statement st : block.getStatements()) {
                    if (st == child) {
                        break;
                    }
                    Optional<Type> t = typeDeclaredBy(st, name);
                    if (t.isPresent()) {
                        return t;
                    }
                }
            } else if (current instanceof ForStmt forStmt) {
                for (Expression e : forStmt.getInitialization()) {
                    if (e instanceof VariableDeclarationExpr vde && declares(vde, name)) {
                        return Optional.of(vde.getCommonType());
                    }
                }
            } else if (current instanceof ForEachStmt fe) {
                if (declares(fe.getVariable(), name)) {
                    return Optional.of(fe.getVariable().getCommonType());
                }
            } else if (current instanceof TryStmt ts) {
                for (Expression e : ts.getResources()) {
                    if (e instanceof VariableDeclarationExpr vde && declares(vde, name)) {
                        return Optional.of(vde.getCommonType());
                    }
                }
            } else if (current instanceof CatchClause cc) {
                if (cc.getParameter().getNameAsString().equals(name)) {
                    return Optional.of(cc.getParameter().getType());
                }
            } else if (current instanceof LambdaExpr le) {
                for (Parameter p : le.getParameters()) {
                    if (p.getNameAsString().equals(name) && !p.getType().isVarType() && !p.getType().isUnknownType()) {
                        return Optional.of(p.getType());
                    }
                }
            } else if (current instanceof MethodDeclaration md) {
                for (Parameter p : md.getParameters()) {
                    if (p.getNameAsString().equals(name)) {
                        return Optional.of(p.getType());
                    }
                }
            } else if (current instanceof TypeDeclaration<?> td) {
                for (BodyDeclaration<?> member : td.getMembers()) {
                    if (member instanceof FieldDeclaration fd) {
                        for (VariableDeclarator v : fd.getVariables()) {
                            if (v.getNameAsString().equals(name)) {
                                return Optional.of(v.getType());
                            }
                        }
                    }
                }
            }
            child = current;
            current = current.getParentNode().orElse(null);
        }
        return Optional.empty();
    }

    private static Optional<Type> typeDeclaredBy(Statement st, String name) {
        if (st instanceof ExpressionStmt es && es.getExpression() instanceof VariableDeclarationExpr vde && declares(vde, name)) {
            return Optional.of(vde.getCommonType());
        }
        if (st instanceof ForStmt fs) {
            for (Expression e : fs.getInitialization()) {
                if (e instanceof VariableDeclarationExpr vde && declares(vde, name)) {
                    return Optional.of(vde.getCommonType());
                }
            }
        }
        if (st instanceof ForEachStmt fe && declares(fe.getVariable(), name)) {
            return Optional.of(fe.getVariable().getCommonType());
        }
        if (st instanceof TryStmt ts) {
            for (Expression e : ts.getResources()) {
                if (e instanceof VariableDeclarationExpr vde && declares(vde, name)) {
                    return Optional.of(vde.getCommonType());
                }
            }
        }
        return Optional.empty();
    }

    public static boolean declares(VariableDeclarationExpr vde, String name) {
        return vde.getVariables().stream().anyMatch(v -> v.getNameAsString().equals(name));
    }

    /**
     * Element type of an array or a parameterized collection declared type.
     * Returns empty for raw collections, unknown types, and non-iterable types.
     */
    public static Optional<Type> iterableElementType(Type declared) {
        if (declared instanceof ArrayType at) {
            return Optional.of(at.getComponentType());
        }
        if (declared instanceof ClassOrInterfaceType c && COLLECTION_TYPES.contains(c.getNameAsString())) {
            if (c.getTypeArguments().isPresent() && c.getTypeArguments().get().size() == 1) {
                return Optional.of(c.getTypeArguments().get().get(0));
            }
        }
        return Optional.empty();
    }

    /** True when {@code name} is declared as a variable/parameter anywhere inside {@code subtree}. */
    public static boolean declaresName(Node subtree, String name) {
        return subtree.findAll(VariableDeclarator.class).stream().anyMatch(v -> v.getNameAsString().equals(name))
                || subtree.findAll(Parameter.class).stream().anyMatch(p -> p.getNameAsString().equals(name));
    }

    /** Collects all identifiers that appear as a simple name expression inside {@code subtree}. */
    public static Set<String> referencedNames(Node subtree) {
        return subtree.findAll(com.github.javaparser.ast.expr.NameExpr.class).stream()
                .map(com.github.javaparser.ast.expr.NameExpr::getNameAsString)
                .collect(Collectors.toSet());
    }

    /** Fresh variable name derived from {@code base} that does not clash with any name inside {@code scope}. */
    public static String freshName(String base, Node scope) {
        Set<String> used = scope.findAll(com.github.javaparser.ast.expr.NameExpr.class).stream()
                .map(com.github.javaparser.ast.expr.NameExpr::getNameAsString)
                .collect(Collectors.toSet());
        scope.findAll(com.github.javaparser.ast.body.VariableDeclarator.class)
                .forEach(v -> used.add(v.getNameAsString()));
        scope.findAll(Parameter.class).forEach(p -> used.add(p.getNameAsString()));
        if (!used.contains(base)) {
            return base;
        }
        for (int i = 2; ; i++) {
            String candidate = base + i;
            if (!used.contains(candidate)) {
                return candidate;
            }
        }
    }

    /** Returns a copy of the node list with clones of its elements. */
    @SuppressWarnings("unchecked")
    public static <T extends Node> NodeList<T> cloneAll(List<T> nodes) {
        NodeList<T> copy = new NodeList<>();
        for (T n : nodes) {
            copy.add((T) n.clone());
        }
        return copy;
    }
}
