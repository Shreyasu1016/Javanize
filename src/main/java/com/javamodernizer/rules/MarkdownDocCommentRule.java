package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.comments.Comment;
import com.github.javaparser.ast.comments.JavadocComment;
import com.github.javaparser.ast.comments.MarkdownComment;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Rule - plain-text Javadoc comments ({@code /** ... *}{@code /}) become
 * Markdown documentation comments ({@code /// ...}) introduced in Java 23
 * (JEP 467).
 * <p>
 * Only comments with simple prose are converted: HTML tags, inline tags
 * ({@code {@code ...}}) and block tags ({@code @param ...}) are left untouched
 * (with a warning) because their Javadoc rendering differs from Markdown doc
 * comments. Comments are documentation only, so the compiled program is
 * unaffected.
 */
public class MarkdownDocCommentRule implements Rule {

    private static final Pattern HTML_TAG = Pattern.compile("<[a-zA-Z/!][^>]*>");

    @Override
    public String id() {
        return "markdown-doc-comments";
    }

    @Override
    public String name() {
        return "Markdown doc comments (///)";
    }

    @Override
    public int order() {
        return 190;
    }

    @Override
    public int minVersion() {
        return 23;
    }

    @Override
    public String description() {
        return "Converts plain-text Javadoc comments into Markdown doc comments (///) introduced in Java 23.";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        for (Comment comment : new ArrayList<>(cu.getAllContainedComments())) {
            if (!(comment instanceof JavadocComment) || comment instanceof MarkdownComment) {
                continue;
            }
            Optional<Node> owner = comment.getCommentedNode();
            if (owner.isEmpty()) {
                continue;
            }
            Node node = owner.get();
            // Only replace the comment that is actually attached to this node.
            if (node.getComment().isEmpty() || node.getComment().get() != comment) {
                continue;
            }
            int indent = comment.getRange().map(r -> Math.max(0, r.begin.column - 1)).orElse(0);
            String markdown = toMarkdown(comment.getContent(), indent);
            if (markdown == null) {
                context.warn(comment, "Javadoc comment left unchanged: it contains HTML, inline tags or block tags "
                        + "that do not translate directly to a Markdown doc comment.");
                continue;
            }
            context.change(comment, "Converted Javadoc comment to a Markdown doc comment (///)");
            node.setComment(new MarkdownComment(markdown));
        }
    }

    /**
     * Converts the raw Javadoc body to {@code ///} lines, or returns {@code null}
     * when the comment is not plain prose and must be left unchanged.
     */
    private String toMarkdown(String rawContent, int indent) {
        String[] rawLines = rawContent.split("\\R", -1);
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < rawLines.length; i++) {
            String line = cleanLine(rawLines[i], i == 0);
            if (HTML_TAG.matcher(line).find() || line.contains("{@") || line.startsWith("@")) {
                return null;
            }
            lines.add(line);
        }
        while (!lines.isEmpty() && lines.get(0).isEmpty()) {
            lines.remove(0);
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        if (lines.isEmpty()) {
            return null;
        }
        List<String> markdownLines = new ArrayList<>(lines.size());
        for (String line : lines) {
            markdownLines.add(line.isEmpty() ? "///" : "/// " + line);
        }
        return String.join("\n" + " ".repeat(indent), markdownLines);
    }

    private String cleanLine(String rawLine, boolean firstLine) {
        if (firstLine) {
            return rawLine.strip();
        }
        String line = rawLine.stripLeading();
        if (line.startsWith("*")) {
            line = line.substring(1);
            if (line.startsWith(" ")) {
                line = line.substring(1);
            }
        }
        return line.stripTrailing();
    }
}
