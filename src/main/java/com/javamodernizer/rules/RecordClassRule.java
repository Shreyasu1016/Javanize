package com.javamodernizer.rules;

import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.InitializerDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.stmt.ExpressionStmt;
import com.github.javaparser.ast.stmt.LocalClassDeclarationStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Rule 11 - plain immutable data classes (private final fields, one canonical
 * constructor, getters or other methods) become records (Java 16+).
 * <p>
 * Existing getters and other methods are kept so the public API does not change.
 * When the class does not declare equals/hashCode/toString itself, a warning is
 * emitted because records generate value-based implementations.
 */
public class RecordClassRule implements Rule {

    @Override
    public String id() {
        return "record-class";
    }

    @Override
    public String name() {
        return "Data class → record";
    }

    @Override
    public int order() {
        return 130;
    }

    @Override
    public int minVersion() {
        return 16;
    }

    @Override
    public String description() {
        return "Converts immutable data classes with a canonical constructor into records, keeping existing methods.";
    }

    @Override
    public void apply(RuleContext context) {
        List<ClassOrInterfaceDeclaration> classes = new ArrayList<>(context.compilationUnit().findAll(ClassOrInterfaceDeclaration.class));
        for (int i = classes.size() - 1; i >= 0; i--) {
            tryConvert(context, classes.get(i));
        }
    }

    private void tryConvert(RuleContext context, ClassOrInterfaceDeclaration cls) {
        if (cls.isInterface() || cls.isAbstract()) {
            return;
        }
        if (cls.findAncestor(LocalClassDeclarationStmt.class).isPresent()) {
            return;
        }
        if (!cls.getExtendedTypes().isEmpty()) {
            return; // records cannot extend classes
        }
        if (cls.isInnerClass()) {
            context.warn(cls, "Inner class '" + cls.getNameAsString() + "' is not static and cannot become a record; left unchanged.");
            return;
        }
        if (cls.getNameAsString().equals("Record") || cls.getTypeParameters().stream().anyMatch(tp -> tp.getNameAsString().isEmpty())) {
            return;
        }

        List<FieldDeclaration> instanceFields = new ArrayList<>();
        boolean convertible = true;
        String reason = null;
        for (FieldDeclaration field : cls.getFields()) {
            if (field.isStatic()) {
                continue;
            }
            if (!field.isPrivate() || !field.isFinal()) {
                convertible = false;
                reason = "fields must be private and final";
                break;
            }
            if (field.getVariables().size() != 1 || field.getVariable(0).getInitializer().isPresent()) {
                convertible = false;
                reason = "every field must be a single uninitialized declaration";
                break;
            }
            instanceFields.add(field);
        }
        if (!convertible) {
            maybeWarnNearMiss(context, cls, reason);
            return;
        }
        if (instanceFields.isEmpty()) {
            return;
        }
        // A record accessor has the component's name and must be public, so a
        // zero-argument instance method with the same name as a field cannot be
        // carried over unchanged.
        for (BodyDeclaration<?> member : cls.getMembers()) {
            if (member instanceof MethodDeclaration method && !method.isStatic() && method.getParameters().isEmpty()) {
                for (FieldDeclaration field : instanceFields) {
                    String fieldName = field.getVariable(0).getNameAsString();
                    if (fieldName.equals(method.getNameAsString())) {
                        maybeWarnNearMiss(context, cls, "it declares a method named '" + fieldName
                                + "' that would clash with the record accessor");
                        return;
                    }
                }
            }
        }
        for (BodyDeclaration<?> member : cls.getMembers()) {
            if (member instanceof InitializerDeclaration init && !init.isStatic()) {
                maybeWarnNearMiss(context, cls, "it has an instance initializer block");
                return;
            }
        }
        List<ConstructorDeclaration> constructors = cls.getConstructors();
        if (constructors.size() != 1) {
            maybeWarnNearMiss(context, cls, "it must declare exactly one canonical constructor");
            return;
        }
        ConstructorDeclaration constructor = constructors.get(0);
        if (!isCanonicalConstructor(constructor, instanceFields, cls)) {
            maybeWarnNearMiss(context, cls, "its constructor is not a plain canonical constructor");
            return;
        }

        NodeList<Parameter> components = new NodeList<>();
        List<String> componentDescriptions = new ArrayList<>();
        for (FieldDeclaration field : instanceFields) {
            VariableDeclarator v = field.getVariable(0);
            Parameter component = new Parameter(v.getType().clone(), v.getNameAsString());
            if (!field.getAnnotations().isEmpty()) {
                component.setAnnotations(AstUtils.cloneAll(field.getAnnotations()));
            }
            components.add(component);
            componentDescriptions.add(v.getType().asString() + " " + v.getNameAsString());
        }

        NodeList<BodyDeclaration<?>> members = new NodeList<>();
        for (BodyDeclaration<?> member : cls.getMembers()) {
            if (member == constructor) {
                continue;
            }
            if (member instanceof FieldDeclaration fd && !fd.isStatic()) {
                continue; // instance fields become record components
            }
            members.add(member.clone());
        }

        RecordDeclaration record = new RecordDeclaration(AstUtils.cloneAll(cls.getModifiers()), cls.getNameAsString());
        record.setAnnotations(AstUtils.cloneAll(cls.getAnnotations()));
        record.setTypeParameters(AstUtils.cloneAll(cls.getTypeParameters()));
        record.setImplementedTypes(AstUtils.cloneAll(cls.getImplementedTypes()));
        record.setParameters(components);
        record.setMembers(members);

        AstUtils.replace(cls, record);
        context.change(cls, "Converted data class '" + cls.getNameAsString() + "' to record with components ("
                + String.join(", ", componentDescriptions) + ")");

        List<String> missing = new ArrayList<>();
        if (!declaresMethod(cls, "equals", 1)) {
            missing.add("equals");
        }
        if (!declaresMethod(cls, "hashCode", 0)) {
            missing.add("hashCode");
        }
        if (!declaresMethod(cls, "toString", 0)) {
            missing.add("toString");
        }
        if (!missing.isEmpty()) {
            context.warn(cls, "Record '" + cls.getNameAsString() + "' now gets value-based " + String.join("/", missing)
                    + " generated from its components (the original class did not declare "
                    + (missing.size() == 1 ? "it" : "them") + "); verify no code relies on identity semantics.");
        }
    }

    private boolean isCanonicalConstructor(ConstructorDeclaration ctor, List<FieldDeclaration> fields, ClassOrInterfaceDeclaration cls) {
        if (!ctor.getTypeParameters().isEmpty() || !ctor.getAnnotations().isEmpty() || !ctor.getParameters().isEmpty() && ctor.getParameters().stream().anyMatch(p -> p.isVarArgs() || !p.getAnnotations().isEmpty())) {
            return false;
        }
        if (ctor.getParameters().size() != fields.size()) {
            return false;
        }
        for (int i = 0; i < fields.size(); i++) {
            VariableDeclarator field = fields.get(i).getVariable(0);
            Parameter param = ctor.getParameter(i);
            if (!AstUtils.sameTypeText(field.getType(), param.getType())) {
                return false;
            }
        }
        // Canonical constructor access must match the record class access
        if (cls.isPublic() != ctor.isPublic() || cls.isProtected() != ctor.isProtected() || cls.isPrivate() != ctor.isPrivate()) {
            return false;
        }
        if (ctor.getBody().getStatements().size() != fields.size()) {
            return false;
        }
        for (int i = 0; i < fields.size(); i++) {
            VariableDeclarator field = fields.get(i).getVariable(0);
            Parameter param = ctor.getParameter(i);
            Statement st = ctor.getBody().getStatement(i);
            if (!(st instanceof ExpressionStmt es) || !(es.getExpression() instanceof AssignExpr assign)
                    || assign.getOperator() != AssignExpr.Operator.ASSIGN) {
                return false;
            }
            String targetName = assignedFieldName(assign.getTarget());
            if (targetName == null || !targetName.equals(field.getNameAsString())) {
                return false;
            }
            if (!(assign.getValue() instanceof NameExpr value) || !value.getNameAsString().equals(param.getNameAsString())) {
                return false;
            }
        }
        return true;
    }

    private String assignedFieldName(Expression target) {
        if (target instanceof FieldAccessExpr fa && fa.getScope() instanceof ThisExpr) {
            return fa.getNameAsString();
        }
        if (target instanceof NameExpr ne) {
            return ne.getNameAsString();
        }
        return null;
    }

    private boolean declaresMethod(ClassOrInterfaceDeclaration cls, String name, int paramCount) {
        for (MethodDeclaration m : cls.getMethods()) {
            if (m.getNameAsString().equals(name) && m.getParameters().size() == paramCount && !m.isStatic()) {
                return true;
            }
        }
        return false;
    }

    /** Emits a warning for classes that look like data classes but cannot be converted safely. */
    private void maybeWarnNearMiss(RuleContext context, ClassOrInterfaceDeclaration cls, String reason) {
        boolean hasInstanceField = cls.getFields().stream().anyMatch(f -> !f.isStatic());
        boolean hasMatchingCtor = cls.getConstructors().size() == 1
                && cls.getConstructors().get(0).getParameters().size() == cls.getFields().stream().filter(f -> !f.isStatic()).count();
        if (hasInstanceField && hasMatchingCtor) {
            context.warn(cls, "Class '" + cls.getNameAsString() + "' looks like a data class but cannot become a record because "
                    + reason + "; left unchanged.");
        }
    }
}
