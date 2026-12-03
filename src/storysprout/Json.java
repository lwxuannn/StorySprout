package storysprout;

/** String-based JSON encoding and quoted-property decoding for AI replies. */
final class Json {
    static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 32) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }

    /** Reads a named string value, including JSON escape sequences. */
    static String read(String json, String key) {
        int index = json.indexOf("\"" + key + "\"");
        if (index < 0) throw new IllegalArgumentException("Missing " + key);
        index = json.indexOf(':', index + key.length() + 2);
        if (index < 0) throw new IllegalArgumentException("Missing property value");
        do { index++; } while (index < json.length() && Character.isWhitespace(json.charAt(index)));
        if (index >= json.length() || json.charAt(index++) != '"')
            throw new IllegalArgumentException("Expected a string");
        StringBuilder text = new StringBuilder();
        while (index < json.length()) {
            char c = json.charAt(index++);
            if (c == '"') return text.toString();
            if (c != '\\') {
                text.append(c);
                continue;
            }
            if (index >= json.length()) break;
            c = json.charAt(index++);
            switch (c) {
                case '"', '\\', '/' -> text.append(c);
                case 'b' -> text.append('\b');
                case 'f' -> text.append('\f');
                case 'r' -> text.append('\r');
                case 'n' -> text.append('\n');
                case 't' -> text.append('\t');
                case 'u' -> {
                    if (index + 4 > json.length()) throw new IllegalArgumentException("Incomplete escape");
                    text.append((char) Integer.parseInt(json.substring(index, index + 4), 16));
                    index += 4;
                }
                default -> throw new IllegalArgumentException("Invalid escape");
            }
        }
        throw new IllegalArgumentException("Unclosed string");
    }
}
