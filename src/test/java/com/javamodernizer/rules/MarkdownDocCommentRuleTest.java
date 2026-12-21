package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownDocCommentRuleTest {

    private static final String RULE = "markdown-doc-comments";

    @Test
    void convertsASimpleJavadocComment() {
        String source = """
                /** A demo class. */
                class Demo {
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 23, source);
        assertTrue(outcome.convertedCode().contains("/// A demo class."), outcome.convertedCode());
    }

    @Test
    void convertsAMultiLineJavadocComment() {
        String source = """
                class Demo {
                    /**
                     * Returns the total.
                     *
                     * The total is always positive.
                     */
                    int total() {
                        return 1;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 23, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("    /// Returns the total."), code);
        assertTrue(code.contains("    ///"), code);
        assertTrue(code.contains("    /// The total is always positive."), code);
        assertFalse(code.contains("/**"), code);
        assertCompiles(code, 23);
    }

    @Test
    void leavesHtmlAndTagsAloneWithAWarning() {
        String source = """
                class Demo {
                    /**
                     * Returns the <b>total</b>.
                     * @return the total
                     */
                    int total() {
                        return 1;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 23, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("HTML"), outcome.warnings().get(0).message());
    }

    @Test
    void doesNothingBelowJava23() {
        String source = "/** A demo class. */\nclass Demo {\n}\n";
        ConversionOutcome outcome = assertUnchanged(RULE, 21, source);
        assertTrue(outcome.warnings().isEmpty());
    }
}
