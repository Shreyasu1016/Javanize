package com.javamodernizer.rules;

import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.ReferenceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.UnionType;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rule 15 - consecutive catch clauses with identical bodies and unrelated
 * exception types are merged into a single multi-catch clause.
 * <p>
 * Because the engine has no symbol solver, only exception types from a curated
 * table of common JDK exceptions are merged: for those the subtype relation is
 * known exactly, so the rule can prove that no alternative is a subclass of
 * another (which the compiler rejects in multi-catch clauses).
 */
public class MultiCatchRule implements Rule {

    /** simple name -> ancestors (superclass chain) for common JDK exception types. */
    private static final Map<String, List<String>> ANCESTORS = new HashMap<>();

    private static void type(String simpleName, String... ancestors) {
        ANCESTORS.put(simpleName, List.of(ancestors));
    }

    static {
        type("Throwable");
        type("Exception", "Throwable");
        type("Error", "Throwable");
        type("RuntimeException", "Exception", "Throwable");
        type("IOException", "Exception", "Throwable");
        type("SQLException", "Exception", "Throwable");
        type("InterruptedException", "Exception", "Throwable");
        type("CloneNotSupportedException", "Exception", "Throwable");
        type("ReflectiveOperationException", "Exception", "Throwable");
        type("ClassNotFoundException", "ReflectiveOperationException", "Exception", "Throwable");
        type("IllegalAccessException", "ReflectiveOperationException", "Exception", "Throwable");
        type("InstantiationException", "ReflectiveOperationException", "Exception", "Throwable");
        type("NoSuchMethodException", "ReflectiveOperationException", "Exception", "Throwable");
        type("NoSuchFieldException", "ReflectiveOperationException", "Exception", "Throwable");
        type("InvocationTargetException", "ReflectiveOperationException", "Exception", "Throwable");
        type("TimeoutException", "Exception", "Throwable");
        type("ExecutionException", "Exception", "Throwable");
        type("ParseException", "Exception", "Throwable");
        type("URISyntaxException", "Exception", "Throwable");
        type("GeneralSecurityException", "Exception", "Throwable");
        type("IntrospectionException", "Exception", "Throwable");
        type("PrivilegedActionException", "Exception", "Throwable");
        type("TransformerException", "Exception", "Throwable");
        type("SAXException", "Exception", "Throwable");
        type("ParserConfigurationException", "Exception", "Throwable");
        type("NamingException", "Exception", "Throwable");
        type("AWTException", "Exception", "Throwable");
        type("UnsupportedEncodingException", "IOException", "Exception", "Throwable");
        type("FileNotFoundException", "IOException", "Exception", "Throwable");
        type("EOFException", "IOException", "Exception", "Throwable");
        type("CharacterCodingException", "IOException", "Exception", "Throwable");
        type("MalformedURLException", "IOException", "Exception", "Throwable");
        type("UnknownHostException", "IOException", "Exception", "Throwable");
        type("SocketException", "IOException", "Exception", "Throwable");
        type("ConnectException", "SocketException", "IOException", "Exception", "Throwable");
        type("SocketTimeoutException", "InterruptedIOException", "IOException", "Exception", "Throwable");
        type("InterruptedIOException", "IOException", "Exception", "Throwable");
        type("IllegalArgumentException", "RuntimeException", "Exception", "Throwable");
        type("NumberFormatException", "IllegalArgumentException", "RuntimeException", "Exception", "Throwable");
        type("IllegalStateException", "RuntimeException", "Exception", "Throwable");
        type("NullPointerException", "RuntimeException", "Exception", "Throwable");
        type("IndexOutOfBoundsException", "RuntimeException", "Exception", "Throwable");
        type("ArrayIndexOutOfBoundsException", "IndexOutOfBoundsException", "RuntimeException", "Exception", "Throwable");
        type("StringIndexOutOfBoundsException", "IndexOutOfBoundsException", "RuntimeException", "Exception", "Throwable");
        type("UnsupportedOperationException", "RuntimeException", "Exception", "Throwable");
        type("ArithmeticException", "RuntimeException", "Exception", "Throwable");
        type("ClassCastException", "RuntimeException", "Exception", "Throwable");
        type("SecurityException", "RuntimeException", "Exception", "Throwable");
        type("ConcurrentModificationException", "RuntimeException", "Exception", "Throwable");
        type("NoSuchElementException", "RuntimeException", "Exception", "Throwable");
        type("DateTimeException", "RuntimeException", "Exception", "Throwable");
    }

    @Override
    public String id() {
        return "multi-catch";
    }

    @Override
    public String name() {
        return "Multi-catch";
    }

    @Override
    public int order() {
        return 140;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Merges consecutive catch clauses that have identical bodies and unrelated exception types into one multi-catch clause.";
    }

    @Override
    public void apply(RuleContext context) {
        List<TryStmt> tries = new ArrayList<>(context.compilationUnit().findAll(TryStmt.class));
        for (int t = tries.size() - 1; t >= 0; t--) {
            TryStmt tryStmt = tries.get(t);
            merge(context, tryStmt);
        }
    }

    private void merge(RuleContext context, TryStmt tryStmt) {
        NodeList<CatchClause> clauses = tryStmt.getCatchClauses();
        int i = 0;
        while (i < clauses.size() - 1) {
            CatchClause first = clauses.get(i);
            if (!eligible(first)) {
                i++;
                continue;
            }
            List<CatchClause> group = new ArrayList<>();
            group.add(first);
            boolean warnedUnknown = false;
            int j = i + 1;
            while (j < clauses.size()) {
                CatchClause candidate = clauses.get(j);
                if (!eligible(candidate)) {
                    break;
                }
                if (!sameBody(first, candidate)) {
                    break;
                }
                if (hasSideEffectOnParameter(first.getBody(), first.getParameter().getNameAsString())
                        || hasSideEffectOnParameter(candidate.getBody(), candidate.getParameter().getNameAsString())) {
                    break;
                }
                List<String> candidateNames = simpleNames(candidate);
                boolean related = false;
                boolean unknown = false;
                for (CatchClause existing : group) {
                    for (String a : simpleNames(existing)) {
                        for (String b : candidateNames) {
                            if (!ANCESTORS.containsKey(a) || !ANCESTORS.containsKey(b)) {
                                unknown = true;
                            } else if (possiblyRelated(a, b)) {
                                related = true;
                            }
                        }
                    }
                }
                if (related) {
                    break; // known to be related: multi-catch would be illegal
                }
                if (unknown) {
                    if (!warnedUnknown) {
                        context.warn(candidate, "Cannot prove that the exception types of consecutive identical catch clauses are unrelated; left unchanged.");
                        warnedUnknown = true;
                    }
                    break;
                }
                group.add(candidate);
                j++;
            }
            if (group.size() >= 2) {
                // Mutate the first clause's parameter into a union type and drop the
                // duplicates: this keeps the original clause tokens and prints cleanly.
                NodeList<ReferenceType> alternatives = new NodeList<>();
                for (CatchClause clause : group) {
                    alternatives.add((ReferenceType) clause.getParameter().getType().clone());
                }
                first.getParameter().setType(new UnionType(alternatives));
                for (int k = j - 1; k > i; k--) {
                    clauses.get(k).remove();
                }
                context.change(first, "Merged " + group.size() + " identical catch clauses into a multi-catch clause");
                // continue scanning after the merged clause
                i++;
            } else {
                i++;
            }
        }
    }

    private boolean eligible(CatchClause clause) {
        Parameter parameter = clause.getParameter();
        if (!parameter.getAnnotations().isEmpty() || parameter.isVarArgs() || parameter.getType().isUnionType()) {
            return false;
        }
        if (!(parameter.getType() instanceof ClassOrInterfaceType type)) {
            return false;
        }
        return type.getAnnotations().isEmpty();
    }

    private List<String> simpleNames(CatchClause clause) {
        List<String> names = new ArrayList<>();
        Type type = clause.getParameter().getType();
        if (type instanceof ClassOrInterfaceType cit) {
            names.add(cit.getNameAsString());
        }
        return names;
    }

    /** True unless both types are known and provably unrelated by subclassing. */
    private boolean possiblyRelated(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        List<String> ancestorsA = ANCESTORS.get(a);
        List<String> ancestorsB = ANCESTORS.get(b);
        if (ancestorsA == null || ancestorsB == null) {
            return true; // unknown hierarchy: assume related
        }
        return ancestorsA.contains(b) || ancestorsB.contains(a);
    }

    /** Compares two catch bodies after renaming the candidate's parameter to the first clause's parameter. */
    private boolean sameBody(CatchClause first, CatchClause candidate) {
        String firstName = first.getParameter().getNameAsString();
        String candidateName = candidate.getParameter().getNameAsString();
        BlockStmt candidateBody = candidate.getBody().clone();
        if (!firstName.equals(candidateName)) {
            for (NameExpr ne : candidateBody.findAll(NameExpr.class)) {
                if (ne.getNameAsString().equals(candidateName)) {
                    ne.setName(firstName);
                }
            }
        }
        return first.getBody().toString().equals(candidateBody.toString());
    }

    private boolean hasSideEffectOnParameter(BlockStmt body, String name) {
        for (AssignExpr assign : body.findAll(AssignExpr.class)) {
            if (assign.getTarget() instanceof NameExpr ne && ne.getNameAsString().equals(name)) {
                return true;
            }
        }
        for (UnaryExpr unary : body.findAll(UnaryExpr.class)) {
            if (unary.getExpression() instanceof NameExpr ne && ne.getNameAsString().equals(name)
                    && (unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.PREFIX_DECREMENT || unary.getOperator() == UnaryExpr.Operator.POSTFIX_DECREMENT)) {
                return true;
            }
        }
        return false;
    }
}
