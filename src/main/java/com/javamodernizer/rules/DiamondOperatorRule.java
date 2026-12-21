package com.javamodernizer.rules;

import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.javamodernizer.engine.AstUtils;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Rule 3 - explicit type arguments on the right-hand side of a variable
 * declaration become the diamond operator, but only when the declared type and
 * the created type carry identical type arguments (so inference cannot change).
 */
public class DiamondOperatorRule implements Rule {

    @Override
    public String id() {
        return "diamond-operator";
    }

    @Override
    public String name() {
        return "Diamond operator";
    }

    @Override
    public int order() {
        return 30;
    }

    @Override
    public int minVersion() {
        return 8;
    }

    @Override
    public String description() {
        return "Replaces repeated explicit type arguments on the right-hand side of a declaration with <>, when both sides agree.";
    }

    @Override
    public void apply(RuleContext context) {
        List<VariableDeclarator> declarators = new ArrayList<>(context.compilationUnit().findAll(VariableDeclarator.class));
        for (int i = declarators.size() - 1; i >= 0; i--) {
            VariableDeclarator declarator = declarators.get(i);
            if (!(declarator.getType() instanceof ClassOrInterfaceType declared)) {
                continue;
            }
            if (declared.getTypeArguments().isEmpty() || declared.getTypeArguments().get().isEmpty()) {
                continue;
            }
            if (declarator.getInitializer().isEmpty() || !(declarator.getInitializer().get() instanceof ObjectCreationExpr creation)) {
                continue;
            }
            if (creation.getAnonymousClassBody().isPresent()) {
                continue;
            }
            if (!(creation.getType() instanceof ClassOrInterfaceType created)) {
                continue;
            }
            if (created.getTypeArguments().isEmpty() || created.getTypeArguments().get().isEmpty()) {
                continue; // no explicit arguments or already a diamond
            }
            List<String> declaredArgs = AstUtils.typeArgumentStrings(declared);
            List<String> createdArgs = AstUtils.typeArgumentStrings(created);
            if (!declaredArgs.equals(createdArgs)) {
                context.warn(creation, "Type arguments on the right-hand side (" + createdArgs
                        + ") differ from the declared type (" + declaredArgs
                        + "); the diamond operator would change the inferred type, left unchanged.");
                continue;
            }

            ClassOrInterfaceType diamondType = new ClassOrInterfaceType();
            if (created.getScope().isPresent()) {
                diamondType.setScope(created.getScope().get().clone());
            }
            diamondType.setName(created.getNameAsString());
            diamondType.setTypeArguments(new NodeList<>()); // present but empty == diamond

            ObjectCreationExpr replacement = new ObjectCreationExpr();
            replacement.setType(diamondType);
            replacement.setArguments(AstUtils.cloneAll(creation.getArguments()));

            AstUtils.replace(creation, replacement);
            context.change(declarator, "Replaced explicit type arguments on 'new " + created.getNameAsString()
                    + "<...>' with the diamond operator");
        }
    }
}
