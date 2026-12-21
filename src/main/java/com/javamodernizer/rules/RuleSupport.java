package com.javamodernizer.rules;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.stmt.Statement;

import java.util.Optional;

/**
 * Small parsing / printing helpers shared by rules that construct replacement
 * source snippets and parse them into AST nodes.
 */
final class RuleSupport {

    private static final ParserConfiguration CONFIG = new ParserConfiguration()
            .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_25);

    private RuleSupport() {
    }

    static Optional<Expression> parseExpression(String source) {
        ParseResult<Expression> result = new JavaParser(CONFIG).parseExpression(source);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return Optional.empty();
        }
        return result.getResult();
    }

    static Optional<Statement> parseStatement(String source) {
        ParseResult<Statement> result = new JavaParser(CONFIG).parseStatement(source);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return Optional.empty();
        }
        return result.getResult();
    }

    static Optional<BodyDeclaration<?>> parseBodyDeclaration(String source) {
        ParseResult<BodyDeclaration<?>> result = new JavaParser(CONFIG).parseBodyDeclaration(source);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return Optional.empty();
        }
        return result.getResult();
    }

    static Optional<ImportDeclaration> parseImport(String source) {
        ParseResult<ImportDeclaration> result = new JavaParser(CONFIG).parseImport(source);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return Optional.empty();
        }
        return result.getResult();
    }

    static Optional<CompilationUnit> parseCompilationUnit(String source) {
        ParseResult<CompilationUnit> result = new JavaParser(CONFIG).parse(source);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return Optional.empty();
        }
        return result.getResult();
    }

    /** Valid Java source for an expression node (pretty printed, no comments). */
    static String source(Expression expression) {
        return expression.clone().toString();
    }

    /** Runtime value of a string literal or text block. */
    static String literalValue(Expression expression) {
        if (expression instanceof StringLiteralExpr s) {
            return s.asString();
        }
        if (expression instanceof TextBlockLiteralExpr t) {
            return t.asString();
        }
        throw new IllegalArgumentException("Not a string literal: " + expression.getClass().getSimpleName());
    }

    /**
     * Makes sure {@code fqn} (for example {@code java.util.List}) is usable by its
     * simple name in the compilation unit, adding an explicit import when needed.
     * Returns the simple name.
     */
    static String ensureImport(com.github.javaparser.ast.CompilationUnit cu, String fqn) {
        String simple = fqn.substring(fqn.lastIndexOf('.') + 1);
        String pkg = fqn.substring(0, fqn.lastIndexOf('.'));
        boolean samePackage = cu.getPackageDeclaration().map(p -> p.getNameAsString().equals(pkg)).orElse(false);
        if (samePackage) {
            return simple;
        }
        for (com.github.javaparser.ast.ImportDeclaration imp : cu.getImports()) {
            if (imp.isStatic() || imp.isAsterisk()) {
                if (imp.isAsterisk() && !imp.isStatic() && imp.getNameAsString().equals(pkg)) {
                    return simple;
                }
                continue;
            }
            if (imp.getNameAsString().equals(fqn)) {
                return simple;
            }
        }
        // A type with the same simple name declared in this file would clash with the import
        boolean localType = cu.findAll(com.github.javaparser.ast.body.TypeDeclaration.class).stream()
                .anyMatch(t -> t.getNameAsString().equals(simple));
        if (localType) {
            return fqn;
        }
        cu.addImport(fqn);
        return simple;
    }

    /** Quotes a runtime string value as a regular Java string literal. */
    static String quoteString(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
