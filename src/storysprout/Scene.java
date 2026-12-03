package storysprout;

/** One illustrated caption in the story player. */
record Scene(String setting, String symbol, String caption, String illustration) {
    Scene(String setting, String symbol, String caption) {
        this(setting, symbol, caption, "");
    }
    String json() {
        return "{\"setting\":" + Json.quote(setting) + ",\"symbol\":" + Json.quote(symbol)
                + ",\"caption\":" + Json.quote(caption)
                + ",\"illustration\":" + Json.quote(illustration) + "}";
    }
}
