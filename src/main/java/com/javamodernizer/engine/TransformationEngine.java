package com.javamodernizer.engine;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Problem;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.printer.lexicalpreservation.LexicalPreservingPrinter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Runs the enabled, version-compatible rules in a deterministic order against a
 * parsed compilation unit and prints the result with {@link LexicalPreservingPrinter}.
 * <p>
 * Each rule is isolated: if a rule throws, its partial mutations are rolled back by
 * re-parsing the last known-good source and a warning is recorded instead of failing
 * the whole request.
 */
@Service
public class TransformationEngine {

    private static final Logger log = LoggerFactory.getLogger(TransformationEngine.class);

    static {
        JavaParserCompat.ensureInstalled();
    }

    private final RuleRegistry ruleRegistry;

    public TransformationEngine(RuleRegistry ruleRegistry) {
        this.ruleRegistry = ruleRegistry;
    }

    public RuleRegistry ruleRegistry() {
        return ruleRegistry;
    }

    public ConversionOutcome convert(String source, int targetVersion, Set<String> enabledRuleIds) {
        ParseResult<CompilationUnit> parsed = parse(source);
        boolean wrappedSnippet = false;
        if (!parsed.isSuccessful() || parsed.getResult().isEmpty()) {
            for (String candidate : wrapFragment(source)) {
                ParseResult<CompilationUnit> retry = parse(candidate);
                if (retry.isSuccessful() && retry.getResult().isPresent()) {
                    source = candidate;
                    parsed = retry;
                    wrappedSnippet = true;
                    break;
                }
            }
        }
        if (!parsed.isSuccessful() || parsed.getResult().isEmpty()) {
            return ConversionOutcome.failure(toErrors(parsed));
        }

        CompilationUnit cu = parsed.getResult().get();
        LexicalPreservingPrinter.setup(cu);
        RuleContext context = new RuleContext(cu, targetVersion);
        String lastGoodSource = source;
        boolean modified = false;

        for (Rule rule : ruleRegistry.rules()) {
            if (!enabledRuleIds.contains(rule.id()) || targetVersion < rule.minVersion()) {
                continue;
            }
            int changeMark = context.changes().size();
            int warningMark = context.warnings().size();
            context.beginRule(rule);
            try {
                rule.apply(context);
                context.endRule();
                String override = context.outputOverride();
                context.setOutputOverride(null);
                String printed = override != null
                        ? override
                        : LexicalPreservingPrinter.print(context.compilationUnit());
                lastGoodSource = printed;
                if (override != null || context.changes().size() > changeMark) {
                    modified = true;
                }
            } catch (RuntimeException | StackOverflowError ex) {
                context.endRule();
                log.warn("Rule '{}' failed and was rolled back: {}", rule.id(), ex.toString());
                RuleContext restored = rollback(lastGoodSource, targetVersion, context, changeMark, warningMark);
                if (restored != null) {
                    context = restored;
                }
                context.beginRule(rule);
                context.warnAtLine(0, "Rule '" + rule.name() + "' was skipped because the rewrite could not be completed safely.");
                context.endRule();
            }
        }

        List<ChangeRecord> changes = new ArrayList<>(context.changes());
        changes.sort(Comparator.comparingInt(ChangeRecord::line));
        List<WarningRecord> warnings = new ArrayList<>(context.warnings());
        if (wrappedSnippet) {
            warnings.add(new WarningRecord("snippet-wrap", "Snippet wrapping", 0,
                    "The input was not a complete compilation unit, so it was wrapped in "
                            + "'class __Snippet__' to make it parseable. Remove the wrapper "
                            + "from the output if you only needed the inner declarations."));
        }
        warnings.sort(Comparator.comparingInt(WarningRecord::line));

        String converted = modified ? lastGoodSource : source;
        return new ConversionOutcome(converted, List.copyOf(changes), List.copyOf(warnings), List.of());
    }

    /**
     * Best-effort wrappers for pasted fragments that are not a complete
     * compilation unit. Leading {@code package}/{@code import} lines stay
     * outside the synthetic class; the remainder is tried first as class
     * members, then as statements inside a synthetic method.
     */
    private List<String> wrapFragment(String source) {
        String[] lines = source.split("\\R", -1);
        int i = 0;
        StringBuilder prefix = new StringBuilder();
        while (i < lines.length) {
            String trimmed = lines[i].trim();
            if (trimmed.isEmpty() || trimmed.startsWith("package ") || trimmed.startsWith("import ")) {
                prefix.append(lines[i]).append('\n');
                i++;
            } else {
                break;
            }
        }
        StringBuilder body = new StringBuilder();
        for (int j = i; j < lines.length; j++) {
            body.append(lines[j]).append('\n');
        }
        if (body.toString().isBlank()) {
            return List.of();
        }
        String head = prefix.toString();
        String fragment = body.toString();
        return List.of(
                head + "class __Snippet__ {\n" + fragment + "}\n",
                head + "class __Snippet__ {\n    void __snippet() {\n" + fragment + "    }\n}\n");
    }

    private RuleContext rollback(String lastGoodSource, int targetVersion, RuleContext failedContext,
                                 int changeMark, int warningMark) {
        ParseResult<CompilationUnit> reparsed = parse(lastGoodSource);
        if (!reparsed.isSuccessful() || reparsed.getResult().isEmpty()) {
            return null;
        }
        CompilationUnit restoredCu = reparsed.getResult().get();
        LexicalPreservingPrinter.setup(restoredCu);
        RuleContext restored = new RuleContext(restoredCu, targetVersion);
        restored.changes().addAll(failedContext.changes().subList(0, Math.min(changeMark, failedContext.changes().size())));
        restored.warnings().addAll(failedContext.warnings().subList(0, Math.min(warningMark, failedContext.warnings().size())));
        return restored;
    }

    private ParseResult<CompilationUnit> parse(String source) {
        ParserConfiguration configuration = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_25)
                .setAttributeComments(true)
                .setStoreTokens(true);
        JavaParser parser = new JavaParser(configuration);
        try {
            return parser.parse(source);
        } catch (RuntimeException ex) {
            // Extremely malformed input: convert to a normal parse failure
            log.debug("Parser threw on malformed input: {}", ex.toString());
            return new ParseResult<>(null, List.of(new Problem("Unable to parse source: " + safeMessage(ex), null, null)), null);
        }
    }

    private List<ConversionError> toErrors(ParseResult<CompilationUnit> parsed) {
        List<ConversionError> errors = new ArrayList<>();
        for (Problem problem : parsed.getProblems()) {
            Integer line = null;
            Integer column = null;
            if (problem.getLocation().isPresent()) {
                Range range = problem.getLocation().get().toRange().orElse(null);
                if (range != null) {
                    line = range.begin.line;
                    column = range.begin.column;
                }
            }
            String message = problem.getMessage() == null ? "Syntax error" : problem.getMessage().replaceAll("\\s+", " ").trim();
            errors.add(new ConversionError(message, line, column));
        }
        if (errors.isEmpty()) {
            errors.add(ConversionError.of("Unable to parse Java source"));
        }
        return errors;
    }

    private static String safeMessage(Throwable ex) {
        String m = ex.getMessage();
        return (m == null || m.isBlank()) ? ex.getClass().getSimpleName() : m;
    }
}
