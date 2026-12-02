package storysprout;

/** A word from the story, its meaning, and translations in three languages. */
record Vocabulary(String word, String definition, String english, String malay, String chinese) {
    String json() {
        return "{\"word\":" + Json.quote(word) + ",\"definition\":" + Json.quote(definition)
                + ",\"translations\":{\"en\":" + Json.quote(english) + ",\"ms\":" + Json.quote(malay)
                + ",\"zh-CN\":" + Json.quote(chinese) + "}}";
    }
}
