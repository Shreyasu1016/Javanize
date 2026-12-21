package com.javamodernizer.rules;

import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.BreakStmt;
import com.github.javaparser.ast.stmt.ContinueStmt;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.SwitchStmt;
import com.github.javaparser.ast.stmt.ThrowStmt;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Rule 9 - classic colon switch statements become arrow switches, and switches
 * whose groups only assign one variable or only return/throw become switch
 * expressions.
 */
public class SwitchExpressionRule implements Rule {

    @Override
    public String id() {
        return "switch-expression";
    }

    @Override
    public String name() {
        return "Switch expression (arrow syntax)";
    }

    @Override
    public int order() {
        return 110;
    }

    @Override
    public int minVersion() {
        return 14;
    }

    @Override
    public String description() {
        return "Converts classic switch statements to arrow syntax, and to switch expressions when every group assigns one result variable or returns a value.";
    }

    @Override
    public void apply(RuleContext context) {
        List<SwitchStmt> switches = new ArrayList<>(context.compilationUnit().findAll(SwitchStmt.class));
        for (int i = switches.size() - 1; i >= 0; i--) {
            tryConvert(context, switches.get(i));
        }
    }

    private record Group(NodeList<Expression> labels, boolean isDefault, List<Statement> body) {
    }

    private void tryConvert(RuleContext context, SwitchStmt switchStmt) {
        List<Group> groups = groupEntries(switchStmt);
        if (groups == null || groups.isEmpty()) {
            return;
        }

        // Fall-through detection and trailing break stripping
        List<List<Statement>> bodies = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            Group group = groups.get(i);
            boolean isLast = i == groups.size() - 1;
            List<Statement> body = new ArrayList<>(group.body());
            if (body.isEmpty()) {
                if (!isLast) {
                    context.warn(switchStmt, "Switch has fall-through between case groups; left unchanged.");
                    return;
                }
                bodies.add(body);
                continue;
            }
            boolean terminates = stripTerminator(body);
            if (!isLast && !terminates) {
                context.warn(switchStmt, "Switch has fall-through between case groups; left unchanged.");
                return;
            }
            bodies.add(body);
        }

        // Local variables shared across groups would change scope in arrow syntax
        if (sharesLocalVariables(groups, bodies)) {
            context.warn(switchStmt, "Switch groups share local variables across case labels; arrow syntax would change their scope, left unchanged.");
            return;
        }

        if (tryAssignmentSwitchExpression(context, switchStmt, groups, bodies)) {
            return;
        }
        if (tryReturnSwitchExpression(context, switchStmt, groups, bodies)) {
            return;
        }
        convertToArrowStatement(context, switchStmt, groups, bodies);
    }

    // ------------------------------------------------------------------
    // Grouping
    // ------------------------------------------------------------------

    private List<Group> groupEntries(SwitchStmt switchStmt) {
        List<Group> groups = new ArrayList<>();
        NodeList<Expression> pendingLabels = new NodeList<>();
        boolean pendingDefault = false;
        boolean any = false;
        for (SwitchEntry entry : switchStmt.getEntries()) {
            any = true;
            if (entry.getType() != SwitchEntry.Type.STATEMENT_GROUP) {
                return null; // already arrow syntax
            }
            if (entry.getGuard().isPresent()) {
                return null;
            }
            if (entry.isDefault()) {
                pendingDefault = true;
            } else {
                pendingLabels.addAll(AstUtils.cloneAll(entry.getLabels()));
            }
            if (!entry.getStatements().isEmpty()) {
                groups.add(new Group(pendingLabels, pendingDefault, new ArrayList<>(entry.getStatements())));
                pendingLabels = new NodeList<>();
                pendingDefault = false;
            }
        }
        if (!any) {
            return null;
        }
        if (!pendingLabels.isEmpty() || pendingDefault) {
            groups.add(new Group(pendingLabels, pendingDefault, List.of()));
        }
        return groups;
    }

    /**
     * Removes a trailing unlabeled {@code break} (also inside a trailing block) and
     * reports whether the group always terminates abruptly.
     */
    private boolean stripTerminator(List<Statement> body) {
        Statement last = body.get(body.size() - 1);
        if (last instanceof BreakStmt br && br.getLabel().isEmpty()) {
            body.remove(body.size() - 1);
            return true;
        }
        if (last instanceof BreakStmt) {
            return false; // labeled break exits an outer loop, switch still falls through
        }
        if (last instanceof ReturnStmt || last instanceof ThrowStmt || last instanceof ContinueStmt) {
            return true;
        }
        if (last instanceof BlockStmt block && !block.getStatements().isEmpty()) {
            Statement innerLast = block.getStatement(block.getStatements().size() - 1);
            if (innerLast instanceof BreakStmt br && br.getLabel().isEmpty()) {
                block.getStatements().remove(block.getStatements().size() - 1);
                if (block.getStatements().isEmpty()) {
                    body.remove(body.size() - 1);
                }
                return true;
            }
            return innerLast instanceof ReturnStmt || innerLast instanceof ThrowStmt || innerLast instanceof ContinueStmt;
        }
        return false;
    }

    private boolean sharesLocalVariables(List<Group> groups, List<List<Statement>> bodies) {
        List<Set<String>> declared = new ArrayList<>();
        List<Set<String>> used = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            Set<String> decl = new HashSet<>();
            for (Statement st : bodies.get(i)) {
                st.findAll(VariableDeclarator.class).forEach(v -> decl.add(v.getNameAsString()));
            }
            Set<String> refs = new HashSet<>();
            for (Statement st : bodies.get(i)) {
                st.findAll(NameExpr.class).forEach(n -> refs.add(n.getNameAsString()));
            }
            declared.add(decl);
            used.add(refs);
        }
        for (int i = 0; i < groups.size(); i++) {
            for (int j = 0; j < groups.size(); j++) {
                if (i == j) {
                    continue;
                }
                for (String name : declared.get(i)) {
                    if (used.get(j).contains(name)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Switch expression assigned to a local variable
    // ------------------------------------------------------------------

    private boolean tryAssignmentSwitchExpression(RuleContext context, SwitchStmt switchStmt,
                                                  List<Group> groups, List<List<Statement>> bodies) {
        boolean hasDefault = groups.stream().anyMatch(Group::isDefault);
        if (!hasDefault) {
            return false;
        }
        if (!(switchStmt.getParentNode().orElse(null) instanceof BlockStmt block)) {
            return false;
        }
        int index = block.getStatements().indexOf(switchStmt);
        if (index <= 0) {
            return false;
        }
        Statement previous = block.getStatement(index - 1);
        if (!(previous instanceof ExpressionStmt es) || !(es.getExpression() instanceof VariableDeclarationExpr vde)
                || vde.getVariables().size() != 1) {
            return false;
        }
        VariableDeclarator declarator = vde.getVariable(0);
        if (declarator.getInitializer().isPresent() || declarator.getType().isVarType()) {
            return false;
        }
        String resultName = declarator.getNameAsString();
        if (referencesName(switchStmt.getSelector(), resultName)) {
            return false;
        }
        List<Expression> values = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++) {
            List<Statement> body = bodies.get(i);
            if (body.size() != 1 || !(body.get(0) instanceof ExpressionStmt stmt)
                    || !(stmt.getExpression() instanceof AssignExpr assign)
                    || assign.getOperator() != AssignExpr.Operator.ASSIGN
                    || !(assign.getTarget() instanceof NameExpr target)
                    || !target.getNameAsString().equals(resultName)) {
                return false;
            }
            Expression value = assign.getValue();
            if (referencesName(value, resultName)) {
                return false;
            }
            values.add(value.clone());
        }

        SwitchExpr switchExpr = new SwitchExpr();
        switchExpr.setSelector(switchStmt.getSelector().clone());
        NodeList<SwitchEntry> entries = new NodeList<>();
        for (int i = 0; i < groups.size(); i++) {
            entries.addAll(expressionEntries(groups.get(i), values.get(i)));
        }
        switchExpr.setEntries(entries);

        declarator.setInitializer(switchExpr);
        switchStmt.remove();
        context.change(switchStmt, "Converted switch statement into a switch expression assigned to '" + resultName + "'");
        return true;
    }

    // ------------------------------------------------------------------
    // return switch (...) { ... }
    // ------------------------------------------------------------------

    private boolean tryReturnSwitchExpression(RuleContext context, SwitchStmt switchStmt,
                                              List<Group> groups, List<List<Statement>> bodies) {
        if (groups.stream().noneMatch(Group::isDefault)) {
            return false;
        }
        if (!(switchStmt.getParentNode().orElse(null) instanceof BlockStmt block)) {
            return false;
        }
        if (block.getStatements().indexOf(switchStmt) != block.getStatements().size() - 1) {
            return false;
        }
        List<Statement> arms = new ArrayList<>();
        for (List<Statement> body : bodies) {
            if (body.size() != 1) {
                return false;
            }
            Statement only = body.get(0);
            if (only instanceof ReturnStmt ret && ret.getExpression().isPresent()) {
                arms.add(new ExpressionStmt(ret.getExpression().get().clone()));
            } else if (only instanceof ThrowStmt thr) {
                arms.add(thr.clone());
            } else {
                return false;
            }
        }

        SwitchExpr switchExpr = new SwitchExpr();
        switchExpr.setSelector(switchStmt.getSelector().clone());
        NodeList<SwitchEntry> entries = new NodeList<>();
        for (int i = 0; i < groups.size(); i++) {
            entries.addAll(statementEntries(groups.get(i), List.of(arms.get(i))));
        }
        switchExpr.setEntries(entries);
        AstUtils.replace(switchStmt, new ReturnStmt(switchExpr));
        context.change(switchStmt, "Converted switch statement into a return switch expression");
        return true;
    }

    // ------------------------------------------------------------------
    // Arrow switch statement
    // ------------------------------------------------------------------

    private void convertToArrowStatement(RuleContext context, SwitchStmt switchStmt,
                                         List<Group> groups, List<List<Statement>> bodies) {
        NodeList<SwitchEntry> entries = new NodeList<>();
        boolean changed = false;
        for (int i = 0; i < groups.size(); i++) {
            List<Statement> body = bodies.get(i);
            if (body.isEmpty()) {
                continue; // an empty group does nothing, exactly like no matching arm
            }
            changed = true;
            entries.addAll(statementEntries(groups.get(i), body));
        }
        if (!changed) {
            return;
        }
        SwitchStmt replacement = new SwitchStmt(switchStmt.getSelector().clone(), entries);
        AstUtils.replace(switchStmt, replacement);
        context.change(switchStmt, "Converted colon switch statement to arrow syntax");
    }

    /** Builds one entry per label (duplicating the value) to avoid a multi-label printing defect in JavaParser's LPP. */
    private List<SwitchEntry> expressionEntries(Group group, Expression value) {
        List<SwitchEntry> result = new ArrayList<>();
        if (group.isDefault()) {
            SwitchEntry entry = new SwitchEntry(new NodeList<>(), SwitchEntry.Type.EXPRESSION,
                    new NodeList<Statement>(new ExpressionStmt(value.clone())));
            entry.setDefault(true);
            result.add(entry);
            return result;
        }
        for (Expression label : group.labels()) {
            result.add(new SwitchEntry(new NodeList<>(label.clone()), SwitchEntry.Type.EXPRESSION,
                    new NodeList<Statement>(new ExpressionStmt(value.clone()))));
        }
        return result;
    }

    /** Builds arrow statement entries: one per label, duplicating the body when a group has several labels. */
    private List<SwitchEntry> statementEntries(Group group, List<Statement> body) {
        SwitchEntry.Type type;
        NodeList<Statement> statements = new NodeList<>();
        if (body.size() == 1 && body.get(0) instanceof ThrowStmt thr) {
            type = SwitchEntry.Type.THROWS_STATEMENT;
            statements.add(thr.clone());
        } else if (body.size() == 1 && body.get(0) instanceof ExpressionStmt es) {
            type = SwitchEntry.Type.EXPRESSION;
            statements.add(es.clone());
        } else {
            type = SwitchEntry.Type.BLOCK;
            NodeList<Statement> blockStatements = new NodeList<>();
            for (Statement st : body) {
                blockStatements.add(st.clone());
            }
            statements.add(new BlockStmt(blockStatements));
        }
        List<SwitchEntry> result = new ArrayList<>();
        if (group.isDefault()) {
            SwitchEntry entry = new SwitchEntry(new NodeList<>(), type, statements);
            entry.setDefault(true);
            result.add(entry);
            return result;
        }
        for (Expression label : group.labels()) {
            NodeList<Statement> copy = new NodeList<>();
            for (Statement st : statements) {
                copy.add(st.clone());
            }
            result.add(new SwitchEntry(new NodeList<>(label.clone()), type, copy));
        }
        return result;
    }

    private boolean referencesName(Expression expression, String name) {
        for (NameExpr ne : expression.findAll(NameExpr.class)) {
            if (ne.getNameAsString().equals(name)) {
                return true;
            }
        }
        return false;
    }
}
