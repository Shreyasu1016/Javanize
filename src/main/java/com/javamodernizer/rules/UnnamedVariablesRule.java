package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.Optional;
import java.util.Set;

/**
 * Rule - unused variables in catch clauses, enhanced-for loops,
 * try-with-resources headers, lambda parameter lists, local variable
 * declarations and pattern matches are renamed to the unnamed variable
 * {@code _} (Java 22+, JEP 456).
 * <p>
 * Renaming a declaration to {@code _} keeps the initializer / resource /
 * element evaluation exactly as before; only the (unused) binding disappears.
 * A variable is renamed only when its name never appears in the scope where it
 * is visible, so shadowing or accidental capture cannot change behavior.
 */
public class UnnamedVariablesRule implements Rule {

    @Override
    public String id() {
        return "unnamed-variables";
    }

    @Override
    public String name() {
        return "Unnamed variables (_)";
    }

    @Override
    public int order() {
        return 180;
    }

    @Override
    public int minVersion() {
        return 22;
    }

    @Override
    public String description() {
        return "Replaces unused catch, for-each, try-with-resources, lambda, local and pattern variables with the unnamed variable '_' (Java 22+).";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        renameUnusedCatchParameters(context, cu);
        renameUnusedForEachVariables(context, cu);
        renameUnusedResources(context, cu);
        renameUnusedLambdaParameters(context, cu);
        renameUnusedLocalVariables(context, cu);
        renameUnusedPatternVariables(context, cu);
    }

    private void renameUnusedCatchParameters(RuleContext context, CompilationUnit cu) {
        for (CatchClause clause : new ArrayList<>(cu.findAll(CatchClause.class))) {
            Parameter parameter = clause.getParameter();
            String name = parameter.getNameAsString();
            if (isUnnamed(name) || parameter.getType().isUnknownType()) {
                continue;
            }
            if (!referencedNames(clause.getBody()).contains(name)) {
                context.change(parameter, "Replaced unused catch parameter '" + name + "' with '_'");
                parameter.setName("_");
            }
        }
    }

    private void renameUnusedForEachVariables(RuleContext context, CompilationUnit cu) {
        for (ForEachStmt loop : new ArrayList<>(cu.findAll(ForEachStmt.class))) {
            VariableDeclarationExpr variable = loop.getVariable();
            if (variable.getVariables().size() != 1) {
                continue;
            }
            VariableDeclarator declarator = variable.getVariable(0);
            String name = declarator.getNameAsString();
            if (isUnnamed(name) || declarator.getType().isUnknownType()) {
                continue;
            }
            if (!referencedNames(loop.getBody()).contains(name)) {
                context.change(declarator, "Replaced unused for-each variable '" + name + "' with '_'");
                declarator.setName("_");
            }
        }
    }

    private void renameUnusedResources(RuleContext context, CompilationUnit cu) {
        for (TryStmt tryStmt : new ArrayList<>(cu.findAll(TryStmt.class))) {
            for (Expression resource : tryStmt.getResources()) {
                if (!(resource instanceof VariableDeclarationExpr declaration) || declaration.getVariables().size() != 1) {
                    continue;
                }
                VariableDeclarator declarator = declaration.getVariable(0);
                String name = declarator.getNameAsString();
                if (isUnnamed(name) || declarator.getType().isUnknownType()) {
                    continue;
                }
                // Resource variables are visible in the other resources and in the
                // try/catch/finally blocks, so scan the whole statement.
                if (!referencedNames(tryStmt).contains(name)) {
                    context.change(declarator, "Replaced unused try-with-resources variable '" + name + "' with '_'");
                    declarator.setName("_");
                }
            }
        }
    }

    private void renameUnusedLambdaParameters(RuleContext context, CompilationUnit cu) {
        for (LambdaExpr lambda : new ArrayList<>(cu.findAll(LambdaExpr.class))) {
            Set<String> used = referencedNames(lambda.getBody());
            for (Parameter parameter : lambda.getParameters()) {
                String name = parameter.getNameAsString();
                // Implicitly typed and 'var' parameters are printed by LPP as
                // "<type> <old><_>" when renamed, so only explicitly typed
                // parameters are touched.
                if (isUnnamed(name) || parameter.getType().isUnknownType() || parameter.getType().isVarType()) {
                    continue;
                }
                if (!used.contains(name)) {
                    context.change(parameter, "Replaced unused lambda parameter '" + name + "' with '_'");
                    parameter.setName("_");
                }
            }
        }
    }

    private void renameUnusedLocalVariables(RuleContext context, CompilationUnit cu) {
        for (VariableDeclarationExpr declaration : new ArrayList<>(cu.findAll(VariableDeclarationExpr.class))) {
            if (declaration.getVariables().size() != 1) {
                continue;
            }
            Node parent = declaration.getParentNode().orElse(null);
            if (!(parent instanceof ExpressionStmt statement)) {
                continue;
            }
            Node grandParent = statement.getParentNode().orElse(null);
            if (!(grandParent instanceof BlockStmt block)) {
                continue;
            }
            VariableDeclarator declarator = declaration.getVariable(0);
            String name = declarator.getNameAsString();
            if (isUnnamed(name) || declarator.getInitializer().isEmpty() || declarator.getType().isUnknownType()) {
                continue;
            }
            int index = block.getStatements().indexOf(statement);
            if (index < 0) {
                continue;
            }
            boolean referenced = referencedNames(declarator.getInitializer().get()).contains(name);
            if (!referenced) {
                // The variable is in scope for the rest of its enclosing block only.
                for (int i = index + 1; i < block.getStatements().size(); i++) {
                    if (referencedNames(block.getStatement(i)).contains(name)) {
                        referenced = true;
                        break;
                    }
                }
            }
            if (!referenced) {
                context.change(declarator, "Replaced unused local variable '" + name + "' with '_'");
                declarator.setName("_");
            }
        }
    }

    private void renameUnusedPatternVariables(RuleContext context, CompilationUnit cu) {
        // LPP cannot rewrite the type pattern directly under an InstanceOfExpr,
        // so that whole expression is rebuilt from a renamed clone. Record
        // pattern components nested inside it are handled by the second loop.
        for (InstanceOfExpr expr : new ArrayList<>(cu.findAll(InstanceOfExpr.class))) {
            if (!(expr.getPattern().orElse(null) instanceof TypePatternExpr top)) {
                continue;
            }
            if (isUnnamed(top.getNameAsString()) || isNameUsedInScope(expr, top.getNameAsString())) {
                continue;
            }
            InstanceOfExpr copy = expr.clone();
            copy.getPattern().get().asTypePatternExpr().setName("_");
            Optional<Expression> parsed = RuleSupport.parseExpression(copy.toString());
            if (parsed.isEmpty()) {
                continue;
            }
            context.change(expr, "Replaced unused pattern variable '" + top.getNameAsString() + "' with '_'");
            AstUtils.replace(expr, parsed.get());
        }
        // Record pattern components and switch labels are printed correctly by LPP.
        for (TypePatternExpr pattern : new ArrayList<>(cu.findAll(TypePatternExpr.class))) {
            if (pattern.getParentNode().orElse(null) instanceof InstanceOfExpr) {
                continue;
            }
            String name = pattern.getNameAsString();
            if (isUnnamed(name) || isNameUsedInScope(pattern, name)) {
                continue;
            }
            context.change(pattern, "Replaced unused pattern variable '" + name + "' with '_'");
            pattern.setName("_");
        }
    }

    /**
     * True when {@code name} appears as a value reference anywhere in the method,
     * constructor, initializer or lambda that encloses {@code node}. The pattern
     * declaration itself is a SimpleName, not a NameExpr, so it is not counted.
     */
    private static boolean isNameUsedInScope(Node node, String name) {
        Node scope = null;
        Node current = node.getParentNode().orElse(null);
        while (current != null) {
            if (current instanceof MethodDeclaration || current instanceof ConstructorDeclaration
                    || current instanceof InitializerDeclaration || current instanceof LambdaExpr) {
                scope = current;
                break;
            }
            current = current.getParentNode().orElse(null);
        }
        if (scope == null) {
            scope = node.findRootNode();
        }
        return scope.findAll(NameExpr.class).stream()
                .anyMatch(use -> use.getNameAsString().equals(name));
    }

    private static boolean isUnnamed(String name) {
        return "_".equals(name);
    }

    private static Set<String> referencedNames(Node node) {
        return AstUtils.referencedNames(node);
    }
}
