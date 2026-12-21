package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.type.ArrayType;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Rule - a single-file program consisting of one plain top-level class with a
 * main method is turned into a compact source file (Java 25, JEP 512): the
 * class wrapper disappears, its fields and methods become top-level members,
 * and {@code public static void main(String[] args)} becomes an instance
 * {@code void main()} (the {@code args} parameter is kept only when it is used).
 * <p>
 * The rewrite is skipped (with a warning) whenever the class is not a simple,
 * self-contained program: package declaration, inheritance, generics, explicit
 * constructors, nested types, initializer blocks, annotations, a class name that
 * is referenced elsewhere in the file, a {@code main} that is called from other
 * members, or wildcard imports from outside {@code java.base}.
 * <p>
 * Because dissolving a class restructures the whole file, the rule generates
 * the compact source as text and hands it to the engine via
 * {@link RuleContext#setOutputOverride(String)}. It runs last.
 */
public class CompactSourceFileRule implements Rule {

    @Override
    public String id() {
        return "compact-source-file";
    }

    @Override
    public String name() {
        return "Compact source file";
    }

    @Override
    public int order() {
        return 250;
    }

    @Override
    public int minVersion() {
        return 25;
    }

    @Override
    public String description() {
        return "Removes the class wrapper of a single-file program and turns it into a compact source file with an instance main() (Java 25, JEP 512).";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        boolean hasMain = cu.findAll(MethodDeclaration.class).stream()
                .anyMatch(method -> method.getNameAsString().equals("main"));
        if (!hasMain) {
            return; // not a runnable single-file program: nothing to suggest
        }
        if (cu.getPackageDeclaration().isPresent()) {
            warn(context, null, "a package declaration is present");
            return;
        }
        if (cu.getTypes().size() != 1 || !(cu.getTypes().get(0) instanceof ClassOrInterfaceDeclaration cls)) {
            warn(context, null, "the file does not contain exactly one top-level class");
            return;
        }
        String blocker = blocker(cu, cls);
        if (blocker != null) {
            warn(context, cls, blocker);
            return;
        }
        MethodDeclaration main = cls.getMethodsByName("main").get(0);
        String output = build(cu, cls, main);
        if (RuleSupport.parseCompilationUnit(output).isEmpty()) {
            warn(context, cls, "the generated compact source did not parse");
            return;
        }
        context.change(cls, "Converted class '" + cls.getNameAsString()
                + "' into a compact source file with an instance main() (Java 25)");
        context.setOutputOverride(output);
    }

    private void warn(RuleContext context, com.github.javaparser.ast.Node node, String reason) {
        String message = "Cannot convert to a compact source file: " + reason + "; left unchanged.";
        if (node == null) {
            context.warnAtLine(0, message);
        } else {
            context.warn(node, message);
        }
    }

    /** Why the class cannot become a compact source file, or null when it can. */
    private String blocker(CompilationUnit cu, ClassOrInterfaceDeclaration cls) {
        if (cls.isInterface() || cls.isAbstract()) {
            return "the top-level type is an interface or abstract class";
        }
        if (!cls.getAnnotations().isEmpty()) {
            return "the class has annotations";
        }
        if (!cls.getTypeParameters().isEmpty()) {
            return "the class declares type parameters";
        }
        if (!cls.getExtendedTypes().isEmpty() || !cls.getImplementedTypes().isEmpty()) {
            return "the class has inheritance";
        }
        if (!cls.getConstructors().isEmpty()) {
            return "the class declares a constructor";
        }
        for (BodyDeclaration<?> member : cls.getMembers()) {
            if (member instanceof InitializerDeclaration) {
                return "the class has initializer blocks";
            }
            if (member instanceof TypeDeclaration) {
                return "the class contains nested types";
            }
            if (!(member instanceof FieldDeclaration) && !(member instanceof MethodDeclaration)) {
                return "the class contains members that cannot become top-level members";
            }
        }
        if (isClassNameReferenced(cu, cls)) {
            return "the class name is referenced elsewhere in the file";
        }
        List<MethodDeclaration> mains = cls.getMethodsByName("main");
        if (mains.size() != 1) {
            return "the class declares several main methods";
        }
        MethodDeclaration main = mains.get(0);
        if (main.isPrivate()) {
            return "the main method is private";
        }
        if (!isValidMain(main)) {
            return "the main method has a signature that cannot be the entry point";
        }
        if (isMainCalled(cls)) {
            return "main() is called from other members";
        }
        for (ImportDeclaration imp : cu.getImports()) {
            if (imp.isModule() && !imp.getNameAsString().equals("java.base")) {
                return "another module import remains";
            }
            if (imp.isStatic() && imp.isAsterisk()) {
                return "a static wildcard import remains";
            }
            if (!imp.isStatic() && imp.isAsterisk() && !JavaBaseModule.isExportedPackage(imp.getNameAsString())) {
                return "wildcard imports outside java.base remain";
            }
        }
        return null;
    }

    private boolean isValidMain(MethodDeclaration main) {
        if (!main.getType().isVoidType() || !main.getTypeParameters().isEmpty() || main.getBody().isEmpty()) {
            return false;
        }
        if (main.getParameters().isEmpty()) {
            return true;
        }
        if (main.getParameters().size() != 1) {
            return false;
        }
        Parameter parameter = main.getParameter(0);
        if (parameter.isVarArgs()) {
            return parameter.getType() instanceof ClassOrInterfaceType type
                    && type.getNameAsString().equals("String");
        }
        return parameter.getType() instanceof ArrayType array
                && array.getComponentType() instanceof ClassOrInterfaceType type
                && type.getNameAsString().equals("String");
    }

    private boolean isClassNameReferenced(CompilationUnit cu, ClassOrInterfaceDeclaration cls) {
        String name = cls.getNameAsString();
        for (SimpleName simple : cu.findAll(SimpleName.class)) {
            if (simple == cls.getName()) {
                continue;
            }
            if (simple.getIdentifier().equals(name)) {
                return true;
            }
        }
        return false;
    }

    private boolean isMainCalled(ClassOrInterfaceDeclaration cls) {
        for (MethodCallExpr call : cls.findAll(MethodCallExpr.class)) {
            if (call.getNameAsString().equals("main")) {
                return true;
            }
        }
        for (MethodReferenceExpr reference : cls.findAll(MethodReferenceExpr.class)) {
            if (reference.getIdentifier().equals("main")) {
                return true;
            }
        }
        return false;
    }

    private String build(CompilationUnit cu, ClassOrInterfaceDeclaration cls, MethodDeclaration main) {
        StringBuilder out = new StringBuilder();
        if (cls.getComment().isPresent()) {
            out.append(cls.getComment().get()).append('\n');
        }
        int importCount = 0;
        for (ImportDeclaration imp : cu.getImports()) {
            if (isRemovableImport(imp)) {
                continue;
            }
            if (imp.getComment().isPresent()) {
                out.append(imp.getComment().get()).append('\n');
            }
            out.append(imp).append('\n');
            importCount++;
        }
        if (importCount > 0) {
            out.append('\n');
        }
        List<String> members = new ArrayList<>();
        for (BodyDeclaration<?> member : cls.getMembers()) {
            if (member instanceof MethodDeclaration method) {
                MethodDeclaration copy = method.clone();
                copy.getModifiers().removeIf(m -> isAccessModifier(m.getKeyword()));
                if (method == main) {
                    copy.getModifiers().removeIf(m -> m.getKeyword() == Modifier.Keyword.STATIC);
                    if (unusedArgs(main)) {
                        copy.getParameters().clear();
                    }
                }
                members.add(copy.toString());
            } else if (member instanceof FieldDeclaration field) {
                FieldDeclaration copy = field.clone();
                copy.getModifiers().removeIf(m -> isAccessModifier(m.getKeyword()));
                members.add(copy.toString());
            }
        }
        out.append(String.join("\n\n", members)).append('\n');
        return out.toString();
    }

    private boolean isAccessModifier(Modifier.Keyword keyword) {
        return keyword == Modifier.Keyword.PUBLIC
                || keyword == Modifier.Keyword.PRIVATE
                || keyword == Modifier.Keyword.PROTECTED;
    }

    private boolean unusedArgs(MethodDeclaration main) {
        if (main.getParameters().isEmpty()) {
            return true;
        }
        String name = main.getParameter(0).getNameAsString();
        return main.getBody()
                .map(body -> !AstUtils.referencedNames(body).contains(name))
                .orElse(true);
    }

    private boolean isRemovableImport(ImportDeclaration imp) {
        if (imp.getComment().isPresent()) {
            return false;
        }
        if (imp.isModule()) {
            return imp.getNameAsString().equals("java.base");
        }
        return !imp.isStatic() && imp.isAsterisk()
                && JavaBaseModule.isExportedPackage(imp.getNameAsString());
    }
}
