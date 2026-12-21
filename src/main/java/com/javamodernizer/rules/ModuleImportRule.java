package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.PackageDeclaration;
import com.github.javaparser.ast.expr.SimpleName;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Rule - multiple wildcard imports from packages exported by {@code java.base}
 * are replaced by a single {@code import module java.base;} declaration,
 * finalized in Java 25 (JEP 511).
 * <p>
 * Replacing the imports imports every exported {@code java.base} package
 * instead of just the listed ones, so the rule only fires when:
 * <ul>
 *   <li>at least two non-static wildcard imports from {@code java.base} packages
 *       are present,</li>
 *   <li>no other wildcard / module import could become ambiguous,</li>
 *   <li>no simple name used in the file is shared by two {@code java.base}
 *       packages (for example {@code Proxy} or {@code FileSystem}), and</li>
 *   <li>none of the replaced imports carries a comment.</li>
 * </ul>
 */
public class ModuleImportRule implements Rule {

    @Override
    public String id() {
        return "module-imports";
    }

    @Override
    public String name() {
        return "Module imports (import module)";
    }

    @Override
    public int order() {
        return 170;
    }

    @Override
    public int minVersion() {
        return 25;
    }

    @Override
    public String description() {
        return "Replaces multiple wildcard imports from java.base packages with a single 'import module java.base;' declaration (Java 25).";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        List<ImportDeclaration> wildcard = new ArrayList<>();
        ImportDeclaration blocker = null;
        String blockerReason = null;
        for (ImportDeclaration imp : cu.getImports()) {
            if (imp.isModule() && !imp.getNameAsString().equals("java.base")) {
                blocker = imp;
                blockerReason = "another module import remains";
            } else if (imp.isStatic() && imp.isAsterisk()) {
                blocker = imp;
                blockerReason = "a static wildcard import remains";
            } else if (!imp.isStatic() && imp.isAsterisk()) {
                if (!JavaBaseModule.isExportedPackage(imp.getNameAsString())) {
                    blocker = imp;
                    blockerReason = "wildcard imports outside java.base remain";
                } else {
                    wildcard.add(imp);
                }
            }
        }
        if (wildcard.size() < 2) {
            return;
        }
        if (blocker != null) {
            context.warn(blocker, "Cannot replace java.base wildcard imports with 'import module java.base;' while "
                    + blockerReason + " (possible name ambiguity); left unchanged.");
            return;
        }
        for (SimpleName name : cu.findAll(SimpleName.class)) {
            if (name.findAncestor(ImportDeclaration.class).isPresent()
                    || name.findAncestor(PackageDeclaration.class).isPresent()) {
                continue;
            }
            if (JavaBaseModule.AMBIGUOUS_SIMPLE_NAMES.contains(name.getIdentifier())) {
                context.warn(wildcard.get(0), "Cannot replace wildcard imports with 'import module java.base;' because '"
                        + name.getIdentifier() + "' exists in more than one java.base package; left unchanged.");
                return;
            }
        }
        for (ImportDeclaration imp : wildcard) {
            if (imp.getComment().isPresent()) {
                context.warn(imp, "Cannot replace wildcard imports with 'import module java.base;' because an import "
                        + "carries a comment that would be lost; left unchanged.");
                return;
            }
        }
        Optional<ImportDeclaration> moduleImport = RuleSupport.parseImport("import module java.base;");
        if (moduleImport.isEmpty()) {
            return;
        }
        int count = wildcard.size();
        ImportDeclaration first = wildcard.get(0);
        int firstLine = RuleContext.lineOf(first);
        first.replace(moduleImport.get());
        for (int i = 1; i < wildcard.size(); i++) {
            wildcard.get(i).remove();
        }
        context.changeAtLine(firstLine, "Replaced " + count + " wildcard java.base imports with 'import module java.base;'");
    }
}
