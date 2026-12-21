package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rule 12 - concatenations made only of string literals that span multiple lines
 * become text blocks (Java 15+). The generated text block is built so that its
 * runtime value is character-for-character identical to the concatenation.
 */
public class TextBlockRule implements Rule {

    private static final String BASE_INDENT = "        "; // 8 spaces

    @Override
    public String id() {
        return "text-block";
    }

    @Override
    public String name() {
        return "Text blocks";
    }

    @Override
    public int order() {
        return 90;
    }

    @Override
    public int minVersion() {
        return 15;
    }

    @Override
    public String description() {
        return "Converts multi-line concatenations of string literals into text blocks with an identical runtime value.";
    }

    @Override
    public void apply(RuleContext context) {
        List<BinaryExpr> chains = new ArrayList<>();
        for (BinaryExpr binary : context.compilationUnit().findAll(BinaryExpr.class)) {
            if (binary.getOperator() != BinaryExpr.Operator.PLUS) {
                continue;
            }
            Node parent = binary.getParentNode().orElse(null);
            if (parent instanceof BinaryExpr parentBinary && parentBinary.getOperator() == BinaryExpr.Operator.PLUS) {
                continue;
            }
            chains.add(binary);
        }
        for (int i = chains.size() - 1; i >= 0; i--) {
            tryConvert(context, chains.get(i));
        }
    }

    private void tryConvert(RuleContext context, BinaryExpr chain) {
        List<Expression> operands = new ArrayList<>();
        flattenLeft(chain, operands);
        if (operands.size() < 2) {
            return;
        }
        StringBuilder value = new StringBuilder();
        for (Expression operand : operands) {
            if (operand instanceof StringLiteralExpr || operand instanceof TextBlockLiteralExpr) {
                value.append(RuleSupport.literalValue(operand));
            } else {
                return; // not a pure literal concatenation
            }
        }
        String text = value.toString();
        if (!text.contains("\n") || text.contains("\r") || text.contains("\"\"\"")) {
            return; // single-line, carriage returns, or embedded triple quotes: leave unchanged
        }
        String textBlockSource = toTextBlockSource(text);
        Optional<Expression> parsed = RuleSupport.parseExpression(textBlockSource);
        if (parsed.isEmpty()) {
            return;
        }
        AstUtils.replace(chain, parsed.get());
        context.change(chain, "Replaced multi-line string concatenation with a text block");
    }

    private void flattenLeft(Expression expression, List<Expression> operands) {
        if (expression instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.PLUS) {
            flattenLeft(binary.getLeft(), operands);
            operands.add(binary.getRight());
        } else {
            operands.add(expression);
        }
    }

    /**
     * Builds text block source whose runtime value equals {@code value} exactly.
     * Every content line is indented by {@link #BASE_INDENT} and the closing
     * delimiter sits on its own line at the same indentation, so the compiler's
     * incidental-whitespace stripping removes exactly that indentation. When the
     * value does not end with a newline, a {@code \} line continuation before the
     * closing delimiter suppresses the final line terminator.
     */
    static String toTextBlockSource(String value) {
        String[] rawLines = value.split("\n", -1);
        boolean endsWithNewline = value.endsWith("\n");
        int contentLineCount = endsWithNewline ? rawLines.length - 1 : rawLines.length;
        StringBuilder sb = new StringBuilder("\"\"\"\n");
        for (int i = 0; i < contentLineCount; i++) {
            String escaped = escapeLine(rawLines[i]);
            if (!escaped.isEmpty()) {
                sb.append(BASE_INDENT).append(escaped);
            }
            if (i == contentLineCount - 1 && !endsWithNewline) {
                sb.append('\\'); // line continuation: no trailing newline in the value
            }
            sb.append('\n');
        }
        sb.append(BASE_INDENT).append("\"\"\"");
        return sb.toString();
    }

    private static String escapeLine(String line) {
        // Trailing spaces are stripped by text block incidental whitespace rules: escape them with \s
        int end = line.length();
        int trailingSpaces = 0;
        while (end > 0 && line.charAt(end - 1) == ' ') {
            end--;
            trailingSpaces++;
        }
        String body = line.substring(0, end);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20 || c == 0x7f) {
                        sb.append(String.format("\\%03o", (int) c));
                    } else {
                        // Single or double quotes are legal inside text blocks; values containing
                        // a triple quote are rejected before this method is called.
                        sb.append(c);
                    }
                }
            }
        }
        sb.append("\\s".repeat(trailingSpaces));
        return sb.toString();
    }
}
