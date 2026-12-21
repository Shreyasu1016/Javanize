package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Rule 8 - string concatenation patterns become {@code String.join(...)} when
 * they interleave a repeated separator, or {@code "...".formatted(...)} (Java 15+)
 * when they start with a string literal and mix in values.
 */
public class StringJoinFormattedRule implements Rule {

    @Override
    public String id() {
        return "string-join-formatted";
    }

    @Override
    public String name() {
        return "String.join / formatted()";
    }

    @Override
    public int order() {
        return 100;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Rewrites separator-interleaved concatenations as String.join(...) and literal-led concatenations / String.format(...) as formatted() on Java 15+.";
    }

    @Override
    public void apply(RuleContext context) {
        if (context.targetVersion() >= 15) {
            List<MethodCallExpr> calls = new ArrayList<>(context.compilationUnit().findAll(MethodCallExpr.class));
            for (int i = calls.size() - 1; i >= 0; i--) {
                tryStringFormat(context, calls.get(i));
            }
        }

        List<BinaryExpr> chains = new ArrayList<>();
        for (BinaryExpr binary : context.compilationUnit().findAll(BinaryExpr.class)) {
            if (binary.getOperator() != BinaryExpr.Operator.PLUS) {
                continue;
            }
            Node parent = binary.getParentNode().orElse(null);
            if (parent instanceof BinaryExpr parentBinary && parentBinary.getOperator() == BinaryExpr.Operator.PLUS) {
                continue; // handled as part of the outermost chain
            }
            chains.add(binary);
        }
        for (int i = chains.size() - 1; i >= 0; i--) {
            tryChain(context, chains.get(i));
        }
    }

    private void tryStringFormat(RuleContext context, MethodCallExpr call) {
        if (!call.getNameAsString().equals("format") || call.getTypeArguments().isPresent() || call.getArguments().isEmpty()) {
            return;
        }
        if (!(call.getScope().orElse(null) instanceof NameExpr scope) || !scope.getNameAsString().equals("String")) {
            return;
        }
        Expression formatArg = call.getArgument(0);
        boolean literalFormat = formatArg instanceof StringLiteralExpr || formatArg instanceof TextBlockLiteralExpr;
        if (!literalFormat && !isDefinitelyString(formatArg)) {
            return;
        }
        String args = call.getArguments().stream().skip(1).map(RuleSupport::source).collect(Collectors.joining(", "));
        String text = RuleSupport.source(formatArg) + ".formatted(" + args + ")";
        Optional<Expression> parsed = RuleSupport.parseExpression(text);
        if (parsed.isEmpty()) {
            return;
        }
        AstUtils.replace(call, parsed.get());
        context.change(call, "Replaced String.format(...) with String.formatted(...)");
    }

    private void tryChain(RuleContext context, BinaryExpr chain) {
        List<Expression> operands = new ArrayList<>();
        flattenLeft(chain, operands);
        if (operands.size() < 2) {
            return;
        }
        if (tryJoin(context, chain, operands)) {
            return;
        }
        if (context.targetVersion() >= 15) {
            tryFormatted(context, chain, operands);
        }
    }

    /** Flattens a left-associative '+' chain into its operands without crossing parentheses. */
    private void flattenLeft(Expression expression, List<Expression> operands) {
        if (expression instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.PLUS) {
            flattenLeft(binary.getLeft(), operands);
            operands.add(binary.getRight());
        } else {
            operands.add(expression);
        }
    }

    private boolean tryJoin(RuleContext context, BinaryExpr chain, List<Expression> operands) {
        int n = operands.size();
        if (n < 3 || n % 2 == 0) {
            return false;
        }
        Expression separator = operands.get(1);
        String sepText = separator.toString();
        if (!isDefinitelyString(separator)) {
            return false;
        }
        for (int i = 1; i < n; i += 2) {
            if (!operands.get(i).toString().equals(sepText) || !isDefinitelyString(operands.get(i))) {
                return false;
            }
        }
        List<String> elements = new ArrayList<>();
        boolean allElementsAreLiterals = isStringLiteral(separator);
        for (int i = 0; i < n; i += 2) {
            if (!isDefinitelyString(operands.get(i))) {
                return false;
            }
            allElementsAreLiterals &= isStringLiteral(operands.get(i));
            elements.add(RuleSupport.source(operands.get(i)));
        }
        if (allElementsAreLiterals) {
            // A concatenation of string literals only: String.join would be
            // correct but pointless. Leave it for the text-block rule (Java 15+)
            // or untouched on older targets.
            return false;
        }
        String text = "String.join(" + RuleSupport.source(separator) + ", " + String.join(", ", elements) + ")";
        Optional<Expression> parsed = RuleSupport.parseExpression(text);
        if (parsed.isEmpty()) {
            return false;
        }
        AstUtils.replace(chain, parsed.get());
        context.change(chain, "Replaced separator concatenation with String.join(...)");
        return true;
    }

    private void tryFormatted(RuleContext context, BinaryExpr chain, List<Expression> operands) {
        Expression first = operands.get(0);
        if (!(first instanceof StringLiteralExpr || first instanceof TextBlockLiteralExpr)) {
            return;
        }
        StringBuilder format = new StringBuilder();
        List<Expression> args = new ArrayList<>();
        for (Expression operand : operands) {
            if (operand instanceof StringLiteralExpr || operand instanceof TextBlockLiteralExpr) {
                format.append(RuleSupport.literalValue(operand).replace("%", "%%"));
            } else {
                format.append("%s");
                args.add(operand);
            }
        }
        if (args.isEmpty()) {
            return; // pure literal concatenation: nothing to format
        }
        String text = RuleSupport.quoteString(format.toString()) + ".formatted("
                + args.stream().map(RuleSupport::source).collect(Collectors.joining(", ")) + ")";
        Optional<Expression> parsed = RuleSupport.parseExpression(text);
        if (parsed.isEmpty()) {
            return;
        }
        AstUtils.replace(chain, parsed.get());
        context.change(chain, "Replaced string concatenation with String.formatted(...)");
    }

    private static boolean isStringLiteral(Expression expression) {
        if (expression instanceof EnclosedExpr enclosed) {
            return isStringLiteral(enclosed.getInner());
        }
        return expression instanceof StringLiteralExpr || expression instanceof TextBlockLiteralExpr;
    }

    /** Conservative check that an expression is definitely a String. */
    private boolean isDefinitelyString(Expression expression) {
        if (expression instanceof StringLiteralExpr || expression instanceof TextBlockLiteralExpr) {
            return true;
        }
        if (expression instanceof EnclosedExpr enclosed) {
            return isDefinitelyString(enclosed.getInner());
        }
        if (expression instanceof BinaryExpr binary && binary.getOperator() == BinaryExpr.Operator.PLUS) {
            return isDefinitelyString(binary.getLeft()) || isDefinitelyString(binary.getRight());
        }
        if (expression instanceof NameExpr ne) {
            return AstUtils.resolveVariableType(expression, ne.getNameAsString())
                    .map(AstUtils::isStringType).orElse(false);
        }
        if (expression instanceof FieldAccessExpr fa) {
            return AstUtils.resolveVariableType(expression, fa.getNameAsString())
                    .map(AstUtils::isStringType).orElse(false);
        }
        if (expression instanceof MethodCallExpr call && call.getNameAsString().equals("valueOf")
                && call.getScope().orElse(null) instanceof NameExpr scope && scope.getNameAsString().equals("String")) {
            return true;
        }
        return false;
    }
}
