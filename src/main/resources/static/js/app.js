/*
 * Java Modernizer - front-end logic (vanilla JS, no external dependencies).
 * Talks only to the same-origin POST /convert endpoint; CodeMirror 5 is served
 * from the bundled WebJar under /webjars/codemirror/5.62.2/.
 */
(function () {
    'use strict';

    const MAX_INPUT_BYTES = 102400;

    // ------------------------------------------------------------------
    // Built-in old-style examples (valid Java 8 source)
    // ------------------------------------------------------------------
    const EXAMPLES = [
        {
            title: 'Anonymous classes & diamond operator',
            code: String.raw`import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class SortingExample {

    public List<String> sortedNames() {
        List<String> names = new ArrayList<String>();
        names.add("Grace");
        names.add("Ada");
        names.add("Alan");

        names.sort(new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return a.compareTo(b);
            }
        });

        Runnable task = new Runnable() {
            @Override
            public void run() {
                System.out.println(names);
            }
        };
        task.run();
        return names;
    }
}
`
        },
        {
            title: 'Loops, iterators & immutable collections',
            code: String.raw`import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

public class Inventory {

    public int total(int[] prices) {
        int sum = 0;
        for (int i = 0; i < prices.length; i++) {
            sum += prices[i];
        }
        return sum;
    }

    public List<String> upperCaseActive(List<String> names) {
        List<String> result = new ArrayList<>();
        for (String name : names) {
            if (name.startsWith("A")) {
                result.add(name.toUpperCase());
            }
        }
        return result;
    }

    public void removeBlank(List<String> names) {
        Iterator<String> it = names.iterator();
        while (it.hasNext()) {
            String name = it.next();
            if (name.trim().isEmpty()) {
                it.remove();
            }
        }
    }

    public List<String> defaultTags() {
        return Collections.unmodifiableList(Arrays.asList("new", "sale", "featured"));
    }
}
`
        },
        {
            title: 'Data class, switch & instanceof',
            code: String.raw`public class ShapeDescriber {

    public static class Point {
        private final int x;
        private final int y;

        public Point(int x, int y) {
            this.x = x;
            this.y = y;
        }

        public int getX() {
            return x;
        }

        public int getY() {
            return y;
        }
    }

    public String dayType(int day) {
        String type;
        switch (day) {
            case 1:
            case 2:
            case 3:
            case 4:
            case 5:
                type = "weekday";
                break;
            case 6:
            case 7:
                type = "weekend";
                break;
            default:
                type = "unknown";
        }
        return type;
    }

    public int describe(Object value) {
        if (value instanceof String) {
            String s = (String) value;
            return s.length();
        }
        if (value instanceof Integer) {
            Integer n = (Integer) value;
            return n;
        }
        return 0;
    }
}
`
        },
        {
            title: 'String joining, formatted() & text blocks',
            code: String.raw`public class ReportFormatter {

    public String jsonTemplate() {
        return "{\n"
                + "  \"name\": \"Ada\",\n"
                + "  \"role\": \"engineer\"\n"
                + "}";
    }

    public String csv(String a, String b, String c) {
        return a + ", " + b + ", " + c;
    }

    public String greeting(String name, int age) {
        return "Hello " + name + ", age " + age;
    }
}
`
        },
        {
            title: 'Try-with-resources, multi-catch, var & java.time',
            code: String.raw`import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;

public class LegacyIo {

    public String firstLine(String path) throws IOException {
        BufferedReader reader = new BufferedReader(new FileReader(path));
        try {
            return reader.readLine();
        } finally {
            reader.close();
        }
    }

    public void load() {
        try {
            Class.forName("com.example.Driver");
        } catch (ClassNotFoundException e) {
            System.out.println("driver missing");
        } catch (IllegalStateException e) {
            System.out.println("driver missing");
        }
    }

    public String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd").format(new Date());
    }
}
`
        },
        {
            title: 'Hello World → compact source file',
            code: String.raw`import java.util.*;

public class Main {
    public static void main(String[] args) {
        System.out.println("Hello, World!");
    }
}
`
        },
        {
            title: 'Console calculator with Scanner',
            code: String.raw`import java.util.Scanner;

public class Calculator {
    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        System.out.print("First number: ");
        int a = scanner.nextInt();
        System.out.print("Second number: ");
        int b = scanner.nextInt();
        System.out.println("Sum: " + (a + b));
    }
}
`
        },
        {
            title: 'Try/catch and unused variables',
            code: String.raw`import java.io.FileReader;
import java.io.IOException;

public class ReadDemo {
    public static void main(String[] args) {
        try (FileReader reader = new FileReader("input.txt")) {
            System.out.println(reader.read());
        } catch (IOException ex) {
            System.out.println("Could not read the file");
        }
        for (String name : new String[] {"a", "b"}) {
            System.out.println("item");
        }
    }
}
`
        },
        {
            title: 'Kitchen-sink legacy app (all rules)',
            code: String.raw`import java.io.*;
import java.nio.file.*;
import java.text.*;
import java.util.*;

public class LegacyApp {

    public static int indexOfFirst(List<String> names, String prefix) {
        for (int i = 0; i < names.size(); i++) {
            if (names.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    public static List<String> shoutActive(List<String> names) {
        List<String> result = new ArrayList<String>();
        for (String name : names) {
            if (name.startsWith("A")) {
                result.add(name.toUpperCase());
            }
        }
        return result;
    }

    public static void dropBlank(List<String> names) {
        Iterator<String> it = names.iterator();
        while (it.hasNext()) {
            String name = it.next();
            if (name.trim().isEmpty()) {
                it.remove();
            }
        }
    }

    public static List<String> defaultTags() {
        return Collections.unmodifiableList(Arrays.asList("new", "sale", "featured"));
    }

    public static String joinCsv(String a, String b, String c) {
        return a + ", " + b + ", " + c;
    }

    public static String banner(String title) {
        return "{\n"
                + "  \"title\": \"" + title + "\",\n"
                + "  \"status\": \"ok\"\n"
                + "}";
    }

    public static String band(int score) {
        String band;
        switch (score / 10) {
            case 10:
            case 9:
                band = "A";
                break;
            case 8:
                band = "B";
                break;
            case 7:
                band = "C";
                break;
            default:
                band = "F";
        }
        return band;
    }

    public static int sizeOf(Object value) {
        if (value instanceof String) {
            String s = (String) value;
            return s.length();
        }
        if (value instanceof List) {
            List<?> l = (List<?>) value;
            return l.size();
        }
        return 0;
    }

    public static String firstLine(String path) throws IOException {
        BufferedReader reader = new BufferedReader(new FileReader(path));
        try {
            return reader.readLine();
        } finally {
            reader.close();
        }
    }

    public static void loadDriver() {
        try {
            Class.forName("com.example.Driver");
            Files.readString(Path.of("drivers.txt"));
        } catch (ClassNotFoundException e) {
            System.out.println("driver missing");
        } catch (IOException e) {
            System.out.println("driver missing");
        }
    }

    public static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd").format(new Date());
    }

    public static void sortAndPrint(List<String> names) {
        names.sort(new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return a.compareTo(b);
            }
        });
        Runnable task = new Runnable() {
            @Override
            public void run() {
                System.out.println(names);
            }
        };
        task.run();
    }

    public static void main(String[] args) {
        List<String> names = new ArrayList<String>(Arrays.asList("Grace", "Ada", "Alan"));
        System.out.println("First A- name at index " + indexOfFirst(names, "A"));
        System.out.println(shoutActive(names));
        System.out.println("Csv: " + joinCsv("red", "green", "blue"));
        System.out.println(banner("weekly"));
        System.out.println("Band for 87: " + band(87));
        System.out.println("Size of names: " + sizeOf(names));
        System.out.println("Size of text: " + sizeOf("hello"));
        System.out.println("Stamp: " + stamp());
        System.out.println("Tags: " + defaultTags());
        loadDriver();
        try {
            String line = firstLine("data.txt");
            System.out.println("First line: " + line);
        } catch (IOException e) {
            System.out.println("Could not read the file");
        }
        sortAndPrint(names);
        for (String item : names) {
            System.out.println("item");
        }
    }
}
`
        }
    ];

    // ------------------------------------------------------------------
    // State and small helpers
    // ------------------------------------------------------------------
    const state = {
        loading: false,
        fileName: null,
        toastTimer: null,
        files: [],
        activeFile: -1
    };

    let oldEditor = null;
    let newEditor = null;

    function $(id) {
        return document.getElementById(id);
    }

    function clear(node) {
        while (node.firstChild) {
            node.removeChild(node.firstChild);
        }
    }

    function showToast(message, kind) {
        const toast = $('toast');
        toast.textContent = message;
        toast.className = 'toast show' + (kind ? ' ' + kind : '');
        if (state.toastTimer) {
            window.clearTimeout(state.toastTimer);
        }
        state.toastTimer = window.setTimeout(function () {
            toast.className = 'toast' + (kind ? ' ' + kind : '');
        }, 2800);
    }

    function formatBytes(bytes) {
        if (bytes < 1024) {
            return bytes + ' bytes';
        }
        return (bytes / 1024).toFixed(1) + ' KB';
    }

    function plural(count, singular, pluralForm) {
        return count + ' ' + (count === 1 ? singular : pluralForm);
    }

    // ------------------------------------------------------------------
    // Theme (light / dark) with CodeMirror theme switching
    // ------------------------------------------------------------------
    function applyTheme(theme, persist) {
        document.documentElement.setAttribute('data-theme', theme);
        const cmTheme = theme === 'dark' ? 'darcula' : 'eclipse';
        if (oldEditor) {
            oldEditor.setOption('theme', cmTheme);
        }
        if (newEditor) {
            newEditor.setOption('theme', cmTheme);
        }
        const button = $('theme-toggle');
        if (button) {
            button.textContent = theme === 'dark' ? '\u2600\uFE0F Light mode' : '\uD83C\uDF19 Dark mode';
            button.setAttribute('aria-pressed', theme === 'dark' ? 'true' : 'false');
        }
        if (persist) {
            try {
                localStorage.setItem('jm-theme', theme);
            } catch (e) {
                /* storage unavailable: theme still applies for this page view */
            }
        }
    }

    function currentTheme() {
        return document.documentElement.getAttribute('data-theme') === 'dark' ? 'dark' : 'light';
    }

    // ------------------------------------------------------------------
    // CodeMirror editors (with graceful fallback to plain textareas)
    // ------------------------------------------------------------------
    function createEditor(textareaId, theme, placeholder) {
        const textarea = $(textareaId);
        if (typeof CodeMirror === 'undefined') {
            return {
                getValue: function () { return textarea.value; },
                setValue: function (value) {
                    textarea.value = value;
                    textarea.dispatchEvent(new Event('input', { bubbles: true }));
                },
                on: function (event, handler) {
                    if (event === 'change') {
                        textarea.addEventListener('input', handler);
                    }
                },
                focus: function () { textarea.focus(); },
                setOption: function () { }
            };
        }
        return CodeMirror.fromTextArea(textarea, {
            mode: 'text/x-java',
            theme: theme === 'dark' ? 'darcula' : 'eclipse',
            lineNumbers: true,
            matchBrackets: true,
            autoCloseBrackets: true,
            styleActiveLine: true,
            indentUnit: 4,
            tabSize: 4,
            indentWithTabs: false,
            lineWrapping: false,
            placeholder: placeholder,
            extraKeys: {
                'Ctrl-Enter': function () { convert(); },
                'Cmd-Enter': function () { convert(); },
                'Ctrl-/': 'toggleComment',
                'Cmd-/': 'toggleComment',
                'Ctrl-F': 'findPersistent',
                'Cmd-F': 'findPersistent'
            }
        });
    }

    function updateStats() {
        if (!oldEditor || !newEditor) {
            return;
        }
        const oldValue = oldEditor.getValue();
        const newValue = newEditor.getValue();
        $('old-stats').textContent = plural(oldValue ? oldValue.split(/\r\n|\r|\n/).length : 0, 'line', 'lines')
            + ' \u00B7 ' + plural(oldValue.length, 'char', 'chars');
        $('new-stats').textContent = plural(newValue ? newValue.split(/\r\n|\r|\n/).length : 0, 'line', 'lines')
            + ' \u00B7 ' + plural(newValue.length, 'char', 'chars');
    }

    // ------------------------------------------------------------------
    // Rules: version gating and selection
    // ------------------------------------------------------------------
    function getRuleToggles() {
        return Array.prototype.slice.call(document.querySelectorAll('.rule-toggle'));
    }

    function syncRulesToVersion() {
        const target = parseInt($('target-version').value, 10);
        const toggles = getRuleToggles();
        let enabledCount = 0;
        toggles.forEach(function (toggle) {
            const minVersion = parseInt(toggle.getAttribute('data-min-version'), 10);
            const compatible = minVersion <= target;
            toggle.disabled = !compatible;
            const label = toggle.closest('.rule');
            if (label) {
                if (!label.hasAttribute('data-base-title')) {
                    label.setAttribute('data-base-title', label.getAttribute('title') || '');
                }
                const baseTitle = label.getAttribute('data-base-title');
                label.setAttribute('title', compatible ? baseTitle : baseTitle + ' (requires Java ' + minVersion + '+)');
                label.classList.toggle('rule-disabled', !compatible);
            }
            if (compatible && toggle.checked) {
                enabledCount++;
            }
        });
        $('rules-count').textContent = '(' + enabledCount + ' of ' + toggles.length + ' enabled for Java ' + target + ')';
        renderFilesPanel();
    }

    function getEnabledRules() {
        return getRuleToggles()
            .filter(function (toggle) { return toggle.checked && !toggle.disabled; })
            .map(function (toggle) { return toggle.value; });
    }

    // ------------------------------------------------------------------
    // Results rendering
    // ------------------------------------------------------------------
    function resetResults() {
        clear($('summary'));
        clear($('errors-list'));
        clear($('changes-list'));
        clear($('warnings-list'));
        clear($('diff-view'));
        $('results-empty').hidden = false;
        $('errors-block').hidden = true;
        $('warnings-block').hidden = true;
        $('results-body').hidden = true;
    }

    function makeChip(count, singular, pluralForm, activeClass) {
        const chip = document.createElement('span');
        chip.className = 'chip' + (count > 0 ? ' ' + activeClass : '');
        chip.textContent = plural(count, singular, pluralForm);
        return chip;
    }

    function renderSummary(changes, warnings, errors) {
        const summary = $('summary');
        clear(summary);
        summary.appendChild(makeChip(changes, 'change', 'changes', 'has-changes'));
        summary.appendChild(makeChip(warnings, 'warning', 'warnings', 'has-warnings'));
        summary.appendChild(makeChip(errors, 'error', 'errors', 'has-errors'));
    }

    function lineBadge(line, column) {
        const badge = document.createElement('span');
        badge.className = 'line-badge';
        if (line !== null && line !== undefined) {
            badge.textContent = 'L' + line + (column !== null && column !== undefined ? ':' + column : '');
            badge.title = 'Line ' + line + (column ? ', column ' + column : '') + ' of the original code';
        } else {
            badge.textContent = '!';
        }
        return badge;
    }

    function renderErrors(errors) {
        const list = $('errors-list');
        clear(list);
        errors.forEach(function (error) {
            const li = document.createElement('li');
            li.className = 'record record-error';
            li.appendChild(lineBadge(error.line, error.column));
            const body = document.createElement('div');
            body.className = 'record-body';
            const desc = document.createElement('div');
            desc.className = 'record-desc';
            desc.textContent = error.message || 'Unknown error.';
            body.appendChild(desc);
            li.appendChild(body);
            list.appendChild(li);
        });
        $('errors-block').hidden = errors.length === 0;
    }

    function renderRecords(listElement, items, kind) {
        clear(listElement);
        items.forEach(function (item) {
            const li = document.createElement('li');
            li.className = 'record' + (kind === 'warning' ? ' record-warning' : '');

            const badge = document.createElement('span');
            badge.className = 'line-badge';
            const line = typeof item.line === 'number' ? item.line : 0;
            badge.textContent = line > 0 ? 'Line ' + line : '\u2014';
            badge.title = line > 0 ? 'Original line ' + line : 'Not tied to a specific line';
            li.appendChild(badge);

            const body = document.createElement('div');
            body.className = 'record-body';

            const title = document.createElement('div');
            title.className = 'record-title';
            const name = document.createElement('span');
            name.textContent = item.ruleName || item.rule || 'Rule';
            title.appendChild(name);
            if (item.rule) {
                const id = document.createElement('code');
                id.className = 'rule-id';
                id.textContent = item.rule;
                title.appendChild(id);
            }
            body.appendChild(title);

            const desc = document.createElement('div');
            desc.className = 'record-desc';
            desc.textContent = kind === 'warning'
                ? (item.message || '')
                : (item.description || '');
            body.appendChild(desc);

            li.appendChild(body);
            listElement.appendChild(li);
        });
    }

    function renderChanges(changes) {
        const list = $('changes-list');
        if (changes.length === 0) {
            clear(list);
            const li = document.createElement('li');
            li.className = 'record record-empty';
            li.textContent = 'No code changes \u2014 the enabled rules found nothing they could safely rewrite.';
            list.appendChild(li);
            return;
        }
        renderRecords(list, changes, 'change');
    }

    function renderWarnings(warnings) {
        $('warnings-block').hidden = warnings.length === 0;
        renderRecords($('warnings-list'), warnings, 'warning');
    }

    // ------------------------------------------------------------------
    // Line diff (LCS) used for the before/after view
    // ------------------------------------------------------------------
    function splitLines(text) {
        if (!text) {
            return [];
        }
        let normalized = text.replace(/\r\n?/g, '\n');
        if (normalized.charAt(normalized.length - 1) === '\n') {
            normalized = normalized.slice(0, -1);
        }
        return normalized.split('\n');
    }

    /**
     * Returns an array of { type: 'equal' | 'del' | 'ins', oldLine, newLine, text }
     * or null when the changed region is too large for an in-browser LCS table.
     */
    function computeDiff(oldLines, newLines) {
        const n = oldLines.length;
        const m = newLines.length;
        let start = 0;
        while (start < n && start < m && oldLines[start] === newLines[start]) {
            start++;
        }
        let oldEnd = n;
        let newEnd = m;
        while (oldEnd > start && newEnd > start && oldLines[oldEnd - 1] === newLines[newEnd - 1]) {
            oldEnd--;
            newEnd--;
        }

        const ops = [];
        for (let k = 0; k < start; k++) {
            ops.push({ type: 'equal', oldLine: k + 1, newLine: k + 1, text: oldLines[k] });
        }

        const a = oldLines.slice(start, oldEnd);
        const b = newLines.slice(start, newEnd);
        const aLen = a.length;
        const bLen = b.length;

        if (aLen * bLen > 4000000) {
            return null;
        }

        const table = new Array(aLen + 1);
        for (let i = 0; i <= aLen; i++) {
            table[i] = new Uint32Array(bLen + 1);
        }
        for (let i = aLen - 1; i >= 0; i--) {
            const row = table[i];
            const next = table[i + 1];
            for (let j = bLen - 1; j >= 0; j--) {
                row[j] = a[i] === b[j] ? next[j + 1] + 1 : Math.max(next[j], row[j + 1]);
            }
        }

        let i = 0;
        let j = 0;
        while (i < aLen && j < bLen) {
            if (a[i] === b[j]) {
                ops.push({ type: 'equal', oldLine: start + i + 1, newLine: start + j + 1, text: a[i] });
                i++;
                j++;
            } else if (table[i + 1][j] >= table[i][j + 1]) {
                ops.push({ type: 'del', oldLine: start + i + 1, newLine: null, text: a[i] });
                i++;
            } else {
                ops.push({ type: 'ins', oldLine: null, newLine: start + j + 1, text: b[j] });
                j++;
            }
        }
        while (i < aLen) {
            ops.push({ type: 'del', oldLine: start + i + 1, newLine: null, text: a[i] });
            i++;
        }
        while (j < bLen) {
            ops.push({ type: 'ins', oldLine: null, newLine: start + j + 1, text: b[j] });
            j++;
        }
        for (let t = 0; t < n - oldEnd; t++) {
            ops.push({ type: 'equal', oldLine: oldEnd + t + 1, newLine: newEnd + t + 1, text: oldLines[oldEnd + t] });
        }
        return ops;
    }

    function buildHunks(ops, context) {
        const changedIndexes = [];
        for (let i = 0; i < ops.length; i++) {
            if (ops[i].type !== 'equal') {
                changedIndexes.push(i);
            }
        }
        const hunks = [];
        let current = null;
        changedIndexes.forEach(function (index) {
            const from = Math.max(0, index - context);
            const to = Math.min(ops.length - 1, index + context);
            if (current && from <= current.to + 1) {
                current.to = Math.max(current.to, to);
            } else {
                current = { from: from, to: to };
                hunks.push(current);
            }
        });
        return hunks.map(function (hunk) {
            return ops.slice(hunk.from, hunk.to + 1);
        });
    }

    function diffNote(message) {
        const note = document.createElement('div');
        note.className = 'diff-note';
        note.textContent = message;
        return note;
    }

    function renderDiff(oldCode, newCode) {
        const view = $('diff-view');
        clear(view);

        const ops = computeDiff(splitLines(oldCode), splitLines(newCode));
        if (ops === null) {
            view.appendChild(diffNote('This file is too large to diff line by line in the browser. Review the changes list and the Modern Java editor instead.'));
            return;
        }
        const hunks = buildHunks(ops, 2);
        if (hunks.length === 0) {
            view.appendChild(diffNote('No textual differences \u2014 the converted code is identical to the original.'));
            return;
        }

        const table = document.createElement('table');
        table.className = 'diff-table';
        const tbody = document.createElement('tbody');

        hunks.forEach(function (hunk, hunkIndex) {
            if (hunkIndex > 0) {
                const separator = document.createElement('tr');
                separator.className = 'diff-sep';
                const td = document.createElement('td');
                td.colSpan = 4;
                td.textContent = '\u22EF';
                separator.appendChild(td);
                tbody.appendChild(separator);
            }
            hunk.forEach(function (op) {
                const tr = document.createElement('tr');
                tr.className = op.type === 'equal' ? 'diff-equal' : (op.type === 'del' ? 'diff-del' : 'diff-ins');

                const oldNum = document.createElement('td');
                oldNum.className = 'diff-num';
                oldNum.textContent = op.oldLine !== null ? String(op.oldLine) : '';

                const newNum = document.createElement('td');
                newNum.className = 'diff-num';
                newNum.textContent = op.newLine !== null ? String(op.newLine) : '';

                const sign = document.createElement('td');
                sign.className = 'diff-sign';
                sign.textContent = op.type === 'equal' ? ' ' : (op.type === 'del' ? '-' : '+');

                const code = document.createElement('td');
                code.className = 'diff-code';
                code.textContent = op.text.length ? op.text : ' ';

                tr.appendChild(oldNum);
                tr.appendChild(newNum);
                tr.appendChild(sign);
                tr.appendChild(code);
                tbody.appendChild(tr);
            });
        });

        table.appendChild(tbody);
        view.appendChild(table);
    }

    function revealResults() {
        const panel = $('results-panel');
        const rect = panel.getBoundingClientRect();
        if (rect.top > window.innerHeight - 120 || rect.bottom < 0) {
            panel.scrollIntoView({ behavior: 'smooth', block: 'start' });
        }
    }

    function renderResponse(data, sentCode) {
        const errors = Array.isArray(data.errors) ? data.errors : [];
        const changes = Array.isArray(data.changes) ? data.changes : [];
        const warnings = Array.isArray(data.warnings) ? data.warnings : [];

        $('results-empty').hidden = true;
        renderSummary(changes.length, warnings.length, errors.length);

        if (errors.length > 0) {
            renderErrors(errors);
            $('results-body').hidden = true;
            newEditor.setValue('');
            updateStats();
            return;
        }

        $('errors-block').hidden = true;
        const converted = typeof data.convertedCode === 'string' ? data.convertedCode : '';
        newEditor.setValue(converted);
        updateStats();
        renderSizeComparison(sentCode, converted);
        renderChanges(changes);
        renderWarnings(warnings);
        renderDiff(sentCode, converted);
        $('results-body').hidden = false;
    }

    function renderSizeComparison(oldCode, newCode) {
        const countLines = function (text) {
            return text ? text.split(/\r\n|\r|\n/).length : 0;
        };
        const oldLines = countLines(oldCode);
        const newLines = countLines(newCode);
        const delta = newLines - oldLines;
        const chip = document.createElement('span');
        chip.className = 'chip' + (delta < 0 ? ' has-changes' : '');
        chip.textContent = oldLines + ' \u2192 ' + newLines + ' lines'
            + (delta !== 0 ? ' (' + (delta > 0 ? '+' : '') + delta + ')' : '');
        chip.title = 'Size comparison: lines before \u2192 after';
        $('summary').appendChild(chip);
    }

    // ------------------------------------------------------------------
    // Conversion request
    // ------------------------------------------------------------------
    function setLoading(loading) {
        state.loading = loading;
        const button = $('convert-btn');
        button.disabled = loading;
        button.classList.toggle('loading', loading);
        button.setAttribute('aria-busy', loading ? 'true' : 'false');
        button.querySelector('.btn-label').textContent = loading ? 'Converting\u2026' : 'Convert \u2192';
        $('results-panel').setAttribute('aria-busy', loading ? 'true' : 'false');
    }

    async function convert() {
        if (state.loading) {
            return;
        }
        if (inProjectMode()) {
            await convertProject();
            revealResults();
            return;
        }
        const code = oldEditor.getValue();
        if (!code.trim()) {
            showToast('Paste or upload some Java code first.', 'warn');
            oldEditor.focus();
            return;
        }
        const targetVersion = parseInt($('target-version').value, 10);
        const enabledRules = getEnabledRules();
        setLoading(true);
        try {
            const response = await fetch('/convert', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'Accept': 'application/json'
                },
                body: JSON.stringify({
                    code: code,
                    targetVersion: targetVersion,
                    enabledRules: enabledRules
                })
            });
            let data = null;
            try {
                data = await response.json();
            } catch (parseError) {
                data = null;
            }
            if (!data || typeof data !== 'object') {
                data = {
                    convertedCode: '',
                    changes: [],
                    warnings: [],
                    errors: [{ message: 'Unexpected server response (HTTP ' + response.status + '). Please try again.', line: null, column: null }]
                };
            }
            renderResponse(data, code);
        } catch (networkError) {
            renderResponse({
                convertedCode: '',
                changes: [],
                warnings: [],
                errors: [{ message: 'Could not reach the server. Check your connection and try again.', line: null, column: null }]
            }, code);
        } finally {
            setLoading(false);
        }
        revealResults();
    }

    // ------------------------------------------------------------------
    // Copy / download / upload / clear / examples
    // ------------------------------------------------------------------
    function copyOutput() {
        const text = newEditor.getValue();
        if (!text.trim()) {
            showToast('Nothing to copy yet \u2014 run a conversion first.', 'warn');
            return;
        }
        function fallbackCopy() {
            const helper = document.createElement('textarea');
            helper.value = text;
            helper.setAttribute('readonly', '');
            helper.style.position = 'fixed';
            helper.style.left = '-9999px';
            document.body.appendChild(helper);
            helper.select();
            let ok = false;
            try {
                ok = document.execCommand('copy');
            } catch (e) {
                ok = false;
            }
            document.body.removeChild(helper);
            return ok;
        }
        if (navigator.clipboard && window.isSecureContext) {
            navigator.clipboard.writeText(text).then(function () {
                showToast('Modern Java copied to the clipboard.');
            }).catch(function () {
                showToast(fallbackCopy() ? 'Modern Java copied to the clipboard.' : 'Copy failed \u2014 select the code and copy it manually.', 'error');
            });
        } else {
            showToast(fallbackCopy() ? 'Modern Java copied to the clipboard.' : 'Copy failed \u2014 select the code and copy it manually.', 'error');
        }
    }

    function downloadFileName() {
        if (state.fileName) {
            const base = state.fileName.replace(/\.[^./\\]+$/, '');
            return (base || 'Modernized') + 'Modernized.java';
        }
        return 'Modernized.java';
    }

    function downloadOutput() {
        if (inProjectMode()) {
            downloadProject();
            return;
        }
        const text = newEditor.getValue();
        if (!text.trim()) {
            showToast('Nothing to download yet \u2014 run a conversion first.', 'warn');
            return;
        }
        const blob = new Blob([text], { type: 'text/x-java-source;charset=utf-8' });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = downloadFileName();
        document.body.appendChild(link);
        link.click();
        document.body.removeChild(link);
        window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
        showToast('Downloaded ' + link.download + '.');
    }

    function downloadProject() {
        const entries = [];
        state.files.forEach(function (file) {
            if (file.result && file.result.convertedCode) {
                entries.push({ name: 'converted/' + file.path, text: file.result.convertedCode });
            }
        });
        if (entries.length === 0) {
            showToast('Nothing to download yet \u2014 convert the files first.', 'warn');
            return;
        }
        if (!window.JmZip) {
            showToast('The ZIP helper did not load.', 'error');
            return;
        }
        const bytes = window.JmZip.makeZip(entries);
        const blob = new Blob([bytes], { type: 'application/zip' });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = 'Modernized.zip';
        document.body.appendChild(link);
        link.click();
        document.body.removeChild(link);
        window.setTimeout(function () { URL.revokeObjectURL(url); }, 1000);
        showToast('Downloaded ' + plural(entries.length, 'converted file', 'converted files') + ' as Modernized.zip.');
    }

    function handleUpload(event) {
        const input = event.target;
        const selected = input.files ? Array.prototype.slice.call(input.files) : [];
        input.value = '';
        if (selected.length === 0) {
            return;
        }
        const tooBig = selected.find(function (file) { return file.size > MAX_INPUT_BYTES; });
        if (tooBig) {
            showToast(tooBig.name + ' is ' + formatBytes(tooBig.size) + '. The maximum supported input is 100 KB (102400 bytes) per file.', 'error');
            return;
        }
        if (selected.length === 1) {
            loadSingleFile(selected[0]);
            return;
        }
        enterProjectMode(selected);
    }

    function loadSingleFile(file) {
        exitProjectMode();
        const reader = new FileReader();
        reader.onload = function () {
            state.fileName = file.name;
            oldEditor.setValue(String(reader.result || ''));
            newEditor.setValue('');
            resetResults();
            updateStats();
            showToast('Loaded ' + file.name + '.');
            oldEditor.focus();
        };
        reader.onerror = function () {
            showToast('Could not read that file.', 'error');
        };
        reader.readAsText(file);
    }

    function inProjectMode() {
        return state.files.length > 0;
    }

    function enterProjectMode(files) {
        state.fileName = null;
        state.files = files.map(function (file) {
            return { path: file.name, code: '', result: null };
        });
        state.activeFile = 0;
        let remaining = files.length;
        files.forEach(function (file, index) {
            const reader = new FileReader();
            const done = function (code) {
                state.files[index].code = code;
                remaining--;
                if (remaining === 0) {
                    renderFilesPanel();
                    selectFile(0);
                    showToast('Loaded ' + files.length + ' files. Click Convert to process all of them.');
                }
            };
            reader.onload = function () { done(String(reader.result || '')); };
            reader.onerror = function () { done(''); };
            reader.readAsText(file);
        });
    }

    function exitProjectMode(render) {
        state.files = [];
        state.activeFile = -1;
        if (render !== false) {
            renderFilesPanel();
        }
    }

    function renderFilesPanel() {
        const panel = $('files-panel');
        if (!panel) {
            return;
        }
        panel.hidden = !inProjectMode();
        const list = $('files-list');
        clear(list);
        if (!inProjectMode()) {
            $('files-count').textContent = '';
            return;
        }
        $('files-count').textContent = '(' + state.files.length + ' files, Java ' + $('target-version').value + ')';
        state.files.forEach(function (file, index) {
            const item = document.createElement('li');
            item.className = 'file-item' + (index === state.activeFile ? ' active' : '');
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'file-select';
            button.textContent = file.path;
            button.title = file.path;
            button.addEventListener('click', function () { selectFile(index); });
            item.appendChild(button);
            const status = document.createElement('span');
            status.className = 'file-status';
            if (file.result && file.result.errors && file.result.errors.length) {
                status.textContent = 'error';
            } else if (file.result) {
                status.textContent = 'converted';
                status.classList.add('is-done');
            } else {
                status.textContent = 'pending';
            }
            item.appendChild(status);
            list.appendChild(item);
        });
    }

    function selectFile(index) {
        if (!inProjectMode() || index < 0 || index >= state.files.length) {
            return;
        }
        state.activeFile = index;
        const file = state.files[index];
        oldEditor.setValue(file.code);
        updateStats();
        if (file.result) {
            renderResponse(file.result, file.code);
        } else {
            newEditor.setValue('');
            updateStats();
            resetResults();
        }
        renderFilesPanel();
    }

    async function convertProject() {
        const targetVersion = parseInt($('target-version').value, 10);
        const enabledRules = getEnabledRules();
        state.files.forEach(function (file) { file.result = null; });
        setLoading(true);
        let firstError = -1;
        try {
            for (let i = 0; i < state.files.length; i++) {
                const file = state.files[i];
                file.result = await convertOneFile(file.code, targetVersion, enabledRules);
                if (firstError < 0 && file.result.errors && file.result.errors.length) {
                    firstError = i;
                }
                state.activeFile = i;
                renderFilesPanel();
            }
            selectFile(firstError >= 0 ? firstError : 0);
            renderProjectSummary();
        } finally {
            setLoading(false);
        }
    }

    async function convertOneFile(code, targetVersion, enabledRules) {
        try {
            const response = await fetch('/convert', {
                method: 'POST',
                headers: {
                    'Content-Type': 'application/json',
                    'Accept': 'application/json'
                },
                body: JSON.stringify({
                    code: code,
                    targetVersion: targetVersion,
                    enabledRules: enabledRules
                })
            });
            let data = null;
            try {
                data = await response.json();
            } catch (parseError) {
                data = null;
            }
            if (!data || typeof data !== 'object') {
                return {
                    convertedCode: '',
                    changes: [],
                    warnings: [],
                    errors: [{ message: 'Unexpected server response (HTTP ' + response.status + ').', line: null, column: null }]
                };
            }
            return data;
        } catch (networkError) {
            return {
                convertedCode: '',
                changes: [],
                warnings: [],
                errors: [{ message: 'Could not reach the server.', line: null, column: null }]
            };
        }
    }

    function renderProjectSummary() {
        let changes = 0;
        let warnings = 0;
        let errors = 0;
        let converted = 0;
        state.files.forEach(function (file) {
            if (!file.result) {
                return;
            }
            changes += (file.result.changes || []).length;
            warnings += (file.result.warnings || []).length;
            errors += (file.result.errors || []).length;
            if (file.result.convertedCode) {
                converted++;
            }
        });
        const chip = document.createElement('span');
        chip.className = 'chip' + (errors > 0 ? ' has-errors' : ' has-changes');
        chip.textContent = converted + '/' + state.files.length + ' files converted \u00B7 '
            + plural(changes, 'change', 'changes') + ' \u00B7 '
            + plural(warnings, 'warning', 'warnings') + ' \u00B7 '
            + plural(errors, 'error', 'errors');
        $('summary').appendChild(chip);
    }

    function clearAll() {
        oldEditor.setValue('');
        newEditor.setValue('');
        state.fileName = null;
        exitProjectMode();
        $('example-select').value = '';
        resetResults();
        updateStats();
        showToast('Editors cleared.');
        oldEditor.focus();
    }

    function loadExample(index) {
        const example = EXAMPLES[index];
        if (!example) {
            return;
        }
        state.fileName = null;
        exitProjectMode();
        oldEditor.setValue(example.code);
        newEditor.setValue('');
        resetResults();
        updateStats();
        $('example-select').value = '';
        oldEditor.focus();
        showToast('Loaded example: ' + example.title + '. Click Convert \u2192');
    }

    // ------------------------------------------------------------------
    // Wiring
    // ------------------------------------------------------------------
    function init() {
        const theme = currentTheme();
        oldEditor = createEditor('editor-old', theme,
            'Paste your old Java code here, upload a .java file, or load one of the built-in examples\u2026');
        newEditor = createEditor('editor-new', theme,
            'The modernized code will appear here after you click Convert.');

        applyTheme(theme, false);
        oldEditor.on('change', updateStats);
        newEditor.on('change', updateStats);
        updateStats();

        $('theme-toggle').addEventListener('click', function () {
            applyTheme(currentTheme() === 'dark' ? 'light' : 'dark', true);
        });

        $('target-version').addEventListener('change', syncRulesToVersion);
        getRuleToggles().forEach(function (toggle) {
            toggle.addEventListener('change', syncRulesToVersion);
        });
        $('rules-all').addEventListener('click', function () {
            getRuleToggles().forEach(function (toggle) { toggle.checked = true; });
            syncRulesToVersion();
        });
        $('rules-none').addEventListener('click', function () {
            getRuleToggles().forEach(function (toggle) { toggle.checked = false; });
            syncRulesToVersion();
        });
        syncRulesToVersion();

        $('convert-btn').title = 'Convert (Ctrl+Enter)';
        $('convert-btn').addEventListener('click', convert);
        $('copy-btn').addEventListener('click', copyOutput);
        $('download-btn').addEventListener('click', downloadOutput);
        $('upload-btn').addEventListener('click', function () { $('upload-input').click(); });
        $('upload-input').addEventListener('change', handleUpload);
        $('clear-btn').addEventListener('click', clearAll);
        $('files-exit-btn').addEventListener('click', function () {
            exitProjectMode();
            showToast('Project mode closed.');
        });
        $('files-download-btn').addEventListener('click', downloadProject);
        $('example-select').addEventListener('change', function (event) {
            const value = event.target.value;
            if (value !== '') {
                loadExample(parseInt(value, 10));
            }
        });

        resetResults();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
