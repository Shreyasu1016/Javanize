package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convert;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaTimeRuleTest {

    private static final String RULE = "java-time";

    @Test
    void flagsLegacyDateCalendarAndSimpleDateFormatWithoutChangingCode() {
        String source = """
                import java.text.SimpleDateFormat;
                import java.util.Calendar;
                import java.util.Date;

                class Demo {
                    Date now() {
                        return new Date();
                    }

                    Calendar calendar() {
                        return Calendar.getInstance();
                    }

                    SimpleDateFormat format() {
                        return new SimpleDateFormat("yyyy-MM-dd");
                    }
                }
                """;
        ConversionOutcome outcome = convert(RULE, 21, source);
        assertTrue(outcome.errors().isEmpty());
        assertTrue(outcome.changes().isEmpty(), "the java-time rule must never rewrite code");
        assertEquals(source, outcome.convertedCode());
        assertEquals(6, outcome.warnings().size());

        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("'Date'") && w.message().contains("java.time.Instant")));
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("'Calendar'") && w.message().contains("java.time.ZonedDateTime")));
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("'SimpleDateFormat'") && w.message().contains("DateTimeFormatter")));
        assertTrue(outcome.warnings().stream().allMatch(w -> w.rule().equals(RULE)));
        assertTrue(outcome.warnings().stream().allMatch(w -> w.ruleName().contains("java.time")));
        assertTrue(outcome.warnings().stream().allMatch(w -> w.line() > 0));
        assertTrue(outcome.warnings().stream().allMatch(w -> w.message().contains("Left unchanged")));
    }

    @Test
    void flagsParametersFieldsAndStaticFactories() {
        String source = """
                import java.text.DateFormat;
                import java.util.Date;
                import java.util.TimeZone;

                class Demo {
                    private Date lastRun;

                    void schedule(Date when, TimeZone zone) {
                        DateFormat format;
                        format = DateFormat.getDateInstance();
                        System.out.println(format.format(when) + zone);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().size() >= 5, () -> "warnings: " + outcome.warnings());
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("'TimeZone'") && w.message().contains("ZoneId")));
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("'DateFormat'")));
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("parameter")));
    }

    @Test
    void flagsFullyQualifiedJavaSqlTypes() {
        String source = """
                class Demo {
                    java.sql.Timestamp created() {
                        return new java.sql.Timestamp(0L);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("LocalDateTime") || w.message().contains("Instant")));
    }

    @Test
    void doesNotFlagModernJavaTimeCode() {
        String source = """
                import java.time.Instant;
                import java.time.LocalDate;
                import java.time.format.DateTimeFormatter;

                class Demo {
                    String today() {
                        return LocalDate.now().format(DateTimeFormatter.ISO_DATE);
                    }

                    Instant now() {
                        return Instant.now();
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 21, source);
        assertTrue(outcome.warnings().isEmpty(), () -> "unexpected warnings: " + outcome.warnings());
    }

    @Test
    void doesNotFlagUnrelatedTypesWithSimilarNames() {
        String source = """
                class Demo {
                    static class DateRange {
                        int days() {
                            return 7;
                        }
                    }

                    DateRange range() {
                        return new DateRange();
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 21, source);
        assertTrue(outcome.warnings().isEmpty());
        assertFalse(outcome.convertedCode().contains("java.time"));
    }
}
