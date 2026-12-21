package com.javamodernizer.engine;

import com.javamodernizer.rules.AnonymousToLambdaRule;
import com.javamodernizer.rules.CollectionFactoryRule;
import com.javamodernizer.rules.CompactSourceFileRule;
import com.javamodernizer.rules.DiamondOperatorRule;
import com.javamodernizer.rules.EnhancedForRule;
import com.javamodernizer.rules.FlexibleConstructorRule;
import com.javamodernizer.rules.InstanceofPatternRule;
import com.javamodernizer.rules.IoMethodsRule;
import com.javamodernizer.rules.IteratorForEachRule;
import com.javamodernizer.rules.JavaTimeRule;
import com.javamodernizer.rules.LambdaToMethodReferenceRule;
import com.javamodernizer.rules.MarkdownDocCommentRule;
import com.javamodernizer.rules.ModuleImportRule;
import com.javamodernizer.rules.MultiCatchRule;
import com.javamodernizer.rules.RecordClassRule;
import com.javamodernizer.rules.ScopedValueRule;
import com.javamodernizer.rules.SequencedCollectionsRule;
import com.javamodernizer.rules.StreamPipelineRule;
import com.javamodernizer.rules.StringJoinFormattedRule;
import com.javamodernizer.rules.SwitchExpressionRule;
import com.javamodernizer.rules.TextBlockRule;
import com.javamodernizer.rules.TryWithResourcesRule;
import com.javamodernizer.rules.UnnamedVariablesRule;
import com.javamodernizer.rules.VarLocalRule;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The fixed set of 24 transformation rules, constructed explicitly (no classpath
 * scanning) and sorted by their deterministic execution order.
 */
@Component
public class RuleRegistry {

    private final List<Rule> rules;
    private final Map<String, Rule> byId;

    public RuleRegistry() {
        this(List.of(
                new AnonymousToLambdaRule(),
                new LambdaToMethodReferenceRule(),
                new DiamondOperatorRule(),
                new TryWithResourcesRule(),
                new EnhancedForRule(),
                new IteratorForEachRule(),
                new CollectionFactoryRule(),
                new StreamPipelineRule(),
                new TextBlockRule(),
                new StringJoinFormattedRule(),
                new SwitchExpressionRule(),
                new InstanceofPatternRule(),
                new RecordClassRule(),
                new MultiCatchRule(),
                new VarLocalRule(),
                new JavaTimeRule(),
                new ModuleImportRule(),
                new IoMethodsRule(),
                new UnnamedVariablesRule(),
                new SequencedCollectionsRule(),
                new MarkdownDocCommentRule(),
                new FlexibleConstructorRule(),
                new ScopedValueRule(),
                new CompactSourceFileRule()));
    }

    public RuleRegistry(List<Rule> rules) {
        this.rules = rules.stream()
                .sorted(Comparator.comparingInt(Rule::order).thenComparing(Rule::id))
                .toList();
        Map<String, Rule> map = new LinkedHashMap<>();
        for (Rule rule : this.rules) {
            if (map.put(rule.id(), rule) != null) {
                throw new IllegalStateException("Duplicate rule id: " + rule.id());
            }
        }
        this.byId = Map.copyOf(map);
    }

    /** All rules in execution order. */
    public List<Rule> rules() {
        return rules;
    }

    public Optional<Rule> find(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    public boolean contains(String id) {
        return byId.containsKey(id);
    }

    public List<String> ids() {
        return rules.stream().map(Rule::id).toList();
    }
}
