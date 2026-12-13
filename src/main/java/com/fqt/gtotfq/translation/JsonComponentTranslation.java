package com.fqt.gtotfq.translation;

import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A translation plan for a Minecraft JSON text component. Only quoted visible
 * literals are replaced, so every other source byte (including custom click
 * payloads, styles, identifiers and JSON whitespace) survives unchanged.
 */
public final class JsonComponentTranslation {
    private final String original;
    private final List<Literal> literals;
    private final List<String> texts;
    /** Null unless the line is a sentence cut into styled parts. */
    private final Sentence sentence;

    private JsonComponentTranslation(String original, List<Node> nodes, String language) {
        this.original = original;
        sentence = Sentence.of(original, language);
        List<Literal> prepared = new ArrayList<>();
        List<String> payloads = new ArrayList<>();
        for (Node node : nodes) {
            TextFormatUtils.TranslatableText text = TextFormatUtils.prepareLiteralForTranslation(node.text, language);
            List<String> parts = text.getTextsForTranslation();
            if (!parts.isEmpty()) {
                prepared.add(new Literal(node, text, parts.size()));
                payloads.addAll(parts);
            }
        }
        literals = List.copyOf(prepared);
        texts = List.copyOf(payloads);
    }

    static JsonComponentTranslation prepare(String original, String language) {
        List<Node> nodes = visibleLiterals(original);
        return nodes == null ? null : new JsonComponentTranslation(original, nodes, language);
    }

    static boolean hasRenderableText(String original) {
        List<Node> nodes = visibleLiterals(original);
        return nodes != null && !nodes.isEmpty();
    }

    /**
     * Replaces language keys with their texts: {@code {key}} inside literals, and whole
     * {@code "translate": "key"} fields, which most styled lines of the GTO pack consist of.
     */
    static String resolveTranslationKeys(String original) {
        Node root = read(original);
        if (root == null || !isComponent(root)) return original;
        List<Edit> edits = new ArrayList<>();
        List<Node> literals = new ArrayList<>();
        collectComponent(root, literals);
        for (Node node : literals) {
            String resolved = TextFormatUtils.resolveLiteralTranslationKeys(node.text);
            if (!resolved.equals(node.text)) edits.add(new Edit(node.start, node.end, new JsonPrimitive(resolved).toString()));
        }
        collectTranslateFields(root, edits);
        return apply(original, edits);
    }

    private record Edit(int start, int end, String text) {}

    private static String apply(String original, List<Edit> edits) {
        if (edits.isEmpty()) return original;
        edits.sort(java.util.Comparator.comparingInt(Edit::start));
        StringBuilder result = new StringBuilder(original.length());
        int position = 0;
        for (Edit edit : edits) {
            result.append(original, position, edit.start).append(edit.text);
            position = edit.end;
        }
        return result.append(original, position, original.length()).toString();
    }

    private static void collectTranslateFields(Node node, List<Edit> edits) {
        if (node == null) return;
        if (node.items != null) node.items.forEach(item -> collectTranslateFields(item, edits));
        if (node.fields == null) return;
        Node key = node.fields.get("translate");
        // Arguments are filled in by the game, so such a text has to stay a key.
        if (isString(key) && !node.fields.containsKey("with") && !node.fields.containsKey("text")) {
            String text = TextFormatUtils.languageText(key.text);
            if (text != null) edits.add(new Edit(node.names.get("translate").start, key.end, "\"text\": " + new JsonPrimitive(text)));
        }
        collectTranslateFields(node.fields.get("extra"), edits);
    }

    /** A line like ["", {"text": "Use the "}, {"text": "machine", "color": "gold"}, {"text": " here"}]. */
    private record Sentence(List<Node> parts, OrderedText text, GlossaryMask mask, String language) {
        static Sentence of(String original, String language) {
            Node root = read(original);
            if (root == null || root.items == null || root.items.size() < 2) return null;
            List<Node> parts = new ArrayList<>();
            List<OrderedText.Gap> gaps = new ArrayList<>();
            Map<String, String> plain = null;
            for (Node item : root.items) {
                Node literal = item.text != null ? item : item.fields == null ? null : item.fields.get("text");
                if (!isString(literal) || item.fields != null && (item.fields.containsKey("extra")
                        || item.fields.containsKey("hoverEvent") || item.fields.containsKey("hover_event"))) return null;
                // Colour codes and {tags} inside a part are handled part by part.
                if (literal.text.matches("(?s).*[§&{}].*")) return null;
                if (literal.text.isEmpty()) continue; // "" at the start keeps its neighbours from inheriting a style
                // Whatever looks different from the beginning of the line is a styled part.
                Map<String, String> style = new LinkedHashMap<>();
                if (item.fields != null) item.fields.forEach((name, value) -> {
                    if (value != literal) style.put(name, original.substring(value.start, value.end));
                });
                if (plain == null) plain = style;
                else gaps.add(style.equals(plain) ? OrderedText.Gap.CLOSE : OrderedText.Gap.OPEN);
                parts.add(literal);
            }
            if (parts.stream().filter(part -> isTranslatableLiteral(part.text)).count() < 2) return null;
            // The pack's styled lines often have no space between a link and the words around it.
            OrderedText text = new OrderedText(parts.stream().map(part -> part.text).toList(), gaps, true);
            return new Sentence(parts, text, GlossaryMask.apply(text.payload(), language, GlossaryManager.getInstance().getGlossary()), language);
        }

        String finish(String original, String translated, List<String> translatedParts) {
            String restored = mask.restore(translated);
            List<String> runs = text.split(restored, language);
            if (runs == null) runs = text.repair(restored, translatedParts, language);
            if (runs == null) return null;
            List<Edit> edits = new ArrayList<>();
            for (int i = 0; i < runs.size(); i++) {
                Node part = parts.get(i);
                if (!runs.get(i).equals(part.text)) edits.add(new Edit(part.start, part.end, new JsonPrimitive(runs.get(i)).toString()));
            }
            return apply(original, edits);
        }
    }

    /** The whole sentence first, if there is one, then every part on its own in case its markers get lost. */
    List<String> getTextsForTranslation() {
        if (sentence == null || texts.isEmpty()) return texts;
        List<String> result = new ArrayList<>();
        result.add(sentence.mask.text());
        result.addAll(texts);
        return result;
    }

    String reconstruct(List<String> translated) {
        if (sentence != null && translated.size() == texts.size() + 1) {
            String whole = sentence.finish(original, translated.get(0), translated.subList(1, translated.size()));
            if (whole != null) return whole;
            translated = translated.subList(1, translated.size());
        }
        // A shortened provider response must not shift text into a different leaf.
        if (translated.size() != texts.size() || translated.stream().anyMatch(s -> s == null)) return original;
        StringBuilder result = new StringBuilder(original.length());
        int sourcePosition = 0;
        int translationPosition = 0;
        for (Literal literal : literals) {
            Node node = literal.node;
            String value = literal.text.reconstruct(translated.subList(translationPosition,
                    translationPosition + literal.count));
            translationPosition += literal.count;
            // Component array strings concatenate directly: spaces at their edges matter.
            value = preserveBoundaryWhitespace(node.text, value);
            result.append(original, sourcePosition, node.start);
            result.append(value.equals(node.text) ? original.substring(node.start, node.end)
                    : new JsonPrimitive(value).toString());
            sourcePosition = node.end;
        }
        return result.append(original, sourcePosition, original.length()).toString();
    }

    private static String preserveBoundaryWhitespace(String source, String translated) {
        if (translated == null || translated.isBlank()) return source;
        int start = 0;
        int end = source.length();
        while (start < end && Character.isWhitespace(source.charAt(start))) start++;
        while (end > start && Character.isWhitespace(source.charAt(end - 1))) end--;
        return source.substring(0, start) + translated.strip() + source.substring(end);
    }

    private static List<Node> visibleLiterals(String original) {
        List<Node> nodes = componentLiterals(original);
        return nodes == null ? null : nodes.stream().filter(n -> isTranslatableLiteral(n.text)).toList();
    }

    private static List<Node> componentLiterals(String original) {
        Node root = read(original);
        if (root == null) return null;
        if (!isComponent(root)) return List.of();
        List<Node> visible = new ArrayList<>();
        collectComponent(root, visible);
        // Hover and extra fields may occur in any order in the source.
        visible.sort(java.util.Comparator.comparingInt(n -> n.start));
        return visible;
    }

    /** Null for anything that is not complete, valid JSON; such technical text is left intact. */
    private static Node read(String original) {
        if (original == null) return null;
        String trimmed = original.trim();
        if (!((trimmed.startsWith("{") && trimmed.endsWith("}"))
                || (trimmed.startsWith("[") && trimmed.endsWith("]")))) return null;
        try {
            // Gson validates all values before the source-span reader visits them.
            JsonParser.parseString(original);
            Reader reader = new Reader(original);
            Node root = reader.readValue(0);
            reader.whitespace();
            return reader.position == original.length() ? root : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static boolean isComponent(Node node) {
        if (node == null) return false;
        if (node.text != null) return true;
        if (node.items != null) return !node.items.isEmpty() && node.items.stream().allMatch(JsonComponentTranslation::isComponent);
        if (node.fields == null) return false;
        Map<String, Node> object = node.fields;
        return isString(object.get("text")) || isString(object.get("translate"))
                || isString(object.get("keybind")) || isString(object.get("selector"))
                || isString(object.get("nbt")) || isScore(object.get("score"));
    }

    private static boolean isScore(Node node) {
        return node != null && node.fields != null && isString(node.fields.get("name"))
                && isString(node.fields.get("objective"));
    }

    private static boolean isString(Node node) {
        return node != null && node.text != null;
    }

    private static void collectComponent(Node node, List<Node> visible) {
        if (!isComponent(node)) return;
        if (node.text != null) {
            visible.add(node);
        } else if (node.items != null) {
            for (Node item : node.items) collectComponent(item, visible);
        } else {
            Map<String, Node> fields = node.fields;
            addLiteral(fields.get("text"), visible);
            if (isString(fields.get("translate"))) addLiteral(fields.get("fallback"), visible);
            collectChildren(fields.get("extra"), visible);
            collectChildren(fields.get("with"), visible);
            collectComponent(fields.get("separator"), visible);
            collectHover(fields.get("hover_event"), visible);
            collectHover(fields.get("hoverEvent"), visible);
        }
    }

    private static void collectChildren(Node node, List<Node> visible) {
        if (node != null && node.items != null) {
            for (Node item : node.items) collectComponent(item, visible);
        }
    }

    private static void collectHover(Node node, List<Node> visible) {
        if (node == null || node.fields == null) return;
        Node action = node.fields.get("action");
        if (!isString(action) || !"show_text".equals(action.text)) return;
        collectComponent(node.fields.get("value"), visible);
        collectComponent(node.fields.get("contents"), visible);
    }

    private static void addLiteral(Node node, List<Node> visible) {
        if (isString(node)) visible.add(node);
    }

    private static boolean isTranslatableLiteral(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty() || trimmed.codePoints().noneMatch(Character::isLetter)) return false;
        // Even in a visible string position, a stand-alone technical token is opaque.
        return !trimmed.matches("(?i)(?:https?|ftp|file)://\\S+|www\\.\\S+")
                && !trimmed.startsWith("/")
                && !trimmed.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                && !trimmed.matches("key\\.[A-Za-z0-9_.-]+")
                && !TextFormatUtils.shouldSkipLiteralLine(trimmed);
    }

    private record Literal(Node node, TextFormatUtils.TranslatableText text, int count) {}

    private static final class Node {
        final int start;
        final int end;
        final String text;
        final Map<String, Node> fields;
        /** Where the names of {@link #fields} are in the source. */
        final Map<String, Node> names = new LinkedHashMap<>();
        final List<Node> items;

        Node(int start, int end, String text, Map<String, Node> fields, List<Node> items) {
            this.start = start;
            this.end = end;
            this.text = text;
            this.fields = fields;
            this.items = items;
        }
    }

    /** A small strict JSON reader retaining the exact extent of every string literal. */
    private static final class Reader {
        final String source;
        int position;

        Reader(String source) {
            this.source = source;
        }

        void whitespace() {
            while (position < source.length() && Character.isWhitespace(source.charAt(position))) position++;
        }

        Node readValue(int depth) {
            if (depth > 128) throw new IllegalArgumentException("Component is too deeply nested");
            whitespace();
            int start = position;
            char token = source.charAt(position);
            if (token == '"') {
                position++;
                while (position < source.length()) {
                    char c = source.charAt(position++);
                    if (c == '\\') position++;
                    else if (c == '"') return new Node(start, position,
                            JsonParser.parseString(source.substring(start, position)).getAsString(), null, null);
                }
                throw new IllegalArgumentException("Unterminated JSON string");
            }
            if (token == '{') {
                position++;
                Map<String, Node> fields = new LinkedHashMap<>();
                Map<String, Node> names = new LinkedHashMap<>();
                whitespace();
                if (take('}')) return new Node(start, position, null, fields, null);
                do {
                    Node key = readValue(depth + 1);
                    if (key.text == null || !take(':')) throw new IllegalArgumentException("Invalid JSON key");
                    if (fields.put(key.text, readValue(depth + 1)) != null) {
                        throw new IllegalArgumentException("Duplicate JSON key");
                    }
                    names.put(key.text, key);
                    whitespace();
                    if (take('}')) {
                        Node object = new Node(start, position, null, fields, null);
                        object.names.putAll(names);
                        return object;
                    }
                } while (take(','));
                throw new IllegalArgumentException("Invalid JSON object");
            }
            if (token == '[') {
                position++;
                List<Node> items = new ArrayList<>();
                whitespace();
                if (take(']')) return new Node(start, position, null, null, items);
                do {
                    items.add(readValue(depth + 1));
                    whitespace();
                    if (take(']')) return new Node(start, position, null, null, items);
                } while (take(','));
                throw new IllegalArgumentException("Invalid JSON array");
            }
            while (position < source.length() && ",]} \t\r\n".indexOf(source.charAt(position)) < 0) position++;
            String primitive = source.substring(start, position);
            if (primitive.isEmpty() || !(primitive.equals("true") || primitive.equals("false") || primitive.equals("null")
                    || primitive.matches("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?"))) {
                throw new IllegalArgumentException("Invalid JSON primitive");
            }
            return new Node(start, position, null, null, null);
        }

        boolean take(char expected) {
            whitespace();
            if (position < source.length() && source.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }
    }
}
