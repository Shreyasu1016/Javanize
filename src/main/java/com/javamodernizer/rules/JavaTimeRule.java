package com.javamodernizer.rules;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rule 16 - detects legacy date/time API usage ({@code java.util.Date},
 * {@code Calendar}, {@code SimpleDateFormat}, ...) and reports a warning with a
 * {@code java.time} suggestion for each site.
 * <p>
 * This rule is deliberately suggestion-only: replacing legacy date/time code
 * changes time zone, leniency, mutability and formatting semantics in ways that
 * cannot be verified from syntax alone, so the code is never modified.
 */
public class JavaTimeRule implements Rule {

    private static final Map<String, String> SUGGESTIONS = new HashMap<>();

    static {
        SUGGESTIONS.put("Date", "java.time.Instant (for timestamps) or java.time.LocalDate / ZonedDateTime (for dates)");
        SUGGESTIONS.put("Calendar", "java.time.ZonedDateTime or java.time.LocalDateTime");
        SUGGESTIONS.put("GregorianCalendar", "java.time.ZonedDateTime or java.time.LocalDateTime");
        SUGGESTIONS.put("SimpleDateFormat", "java.time.format.DateTimeFormatter (which is immutable and thread-safe)");
        SUGGESTIONS.put("DateFormat", "java.time.format.DateTimeFormatter");
        SUGGESTIONS.put("TimeZone", "java.time.ZoneId or java.time.ZoneOffset");
        SUGGESTIONS.put("java.sql.Date", "java.time.LocalDate");
        SUGGESTIONS.put("java.sql.Time", "java.time.LocalTime");
        SUGGESTIONS.put("java.sql.Timestamp", "java.time.LocalDateTime or java.time.Instant");
        SUGGESTIONS.put("java.util.Date", "java.time.Instant (for timestamps) or java.time.LocalDate / ZonedDateTime (for dates)");
        SUGGESTIONS.put("java.util.Calendar", "java.time.ZonedDateTime or java.time.LocalDateTime");
        SUGGESTIONS.put("java.util.GregorianCalendar", "java.time.ZonedDateTime or java.time.LocalDateTime");
        SUGGESTIONS.put("java.util.TimeZone", "java.time.ZoneId or java.time.ZoneOffset");
    }

    @Override
    public String id() {
        return "java-time";
    }

    @Override
    public String name() {
        return "Legacy date/time → java.time (suggestion)";
    }

    @Override
    public int order() {
        return 160;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Flags legacy Date, Calendar, SimpleDateFormat, TimeZone and java.sql date/time usage and suggests java.time replacements; never rewrites code automatically.";
    }

    @Override
    public void apply(RuleContext context) {
        Set<String> reported = new HashSet<>();

        // Declared types: locals, fields, parameters, method return types
        for (VariableDeclarator declarator : context.compilationUnit().findAll(VariableDeclarator.class)) {
            reportType(context, declarator.getType(), declarator, reported, "variable");
        }
        for (Parameter parameter : context.compilationUnit().findAll(Parameter.class)) {
            reportType(context, parameter.getType(), parameter, reported, "parameter");
        }
        for (MethodDeclaration method : context.compilationUnit().findAll(MethodDeclaration.class)) {
            reportType(context, method.getType(), method, reported, "return type");
        }

        // Object creations such as "new Date()" or "new SimpleDateFormat(\"yyyy-MM-dd\")"
        for (ObjectCreationExpr creation : context.compilationUnit().findAll(ObjectCreationExpr.class)) {
            if (creation.getType() instanceof ClassOrInterfaceType cit) {
                reportName(context, legacyName(cit), creation, reported, "object creation");
            }
        }

        // Static factory calls: Calendar.getInstance(), TimeZone.getDefault(), DateFormat.getDateInstance(), ...
        for (MethodCallExpr call : context.compilationUnit().findAll(MethodCallExpr.class)) {
            if (call.getScope().orElse(null) instanceof NameExpr scope) {
                String scopeName = scope.getNameAsString();
                if (scopeName.equals("Calendar") || scopeName.equals("TimeZone") || scopeName.equals("DateFormat")) {
                    reportName(context, scopeName, call, reported, "static factory call");
                }
            }
        }
    }

    private void reportType(RuleContext context, Type type, Node site, Set<String> reported, String role) {
        if (type instanceof ClassOrInterfaceType cit) {
            reportName(context, legacyName(cit), site, reported, role);
        }
    }

    /** Returns the legacy API name (simple or dotted) when {@code cit} refers to a legacy date/time type, else null. */
    private String legacyName(ClassOrInterfaceType cit) {
        String dotted = com.javamodernizer.engine.AstUtils.dottedName(cit);
        if (dotted.contains(".")) {
            return SUGGESTIONS.containsKey(dotted) ? dotted : null;
        }
        if (SUGGESTIONS.containsKey(dotted)) {
            return dotted;
        }
        return null;
    }

    private void reportName(RuleContext context, String legacyName, Node site, Set<String> reported, String role) {
        if (legacyName == null) {
            return;
        }
        String suggestion = SUGGESTIONS.get(legacyName);
        if (suggestion == null) {
            return;
        }
        String simple = legacyName.contains(".") ? legacyName.substring(legacyName.lastIndexOf('.') + 1) : legacyName;
        int line = RuleContext.lineOf(site);
        String key = line + "|" + simple;
        if (!reported.add(key)) {
            return;
        }
        context.warn(site, "Legacy " + role + " uses '" + simple + "' (line " + line
                + "); consider " + suggestion + " instead. Left unchanged automatically: java.time has different "
                + "mutability, time zone and formatting semantics, so migrate this manually.");
    }
}
