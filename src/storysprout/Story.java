package storysprout;

/** The title, identified drawing subject, and exactly three story scenes. */
record Story(long id, String title, String subject, Scene[] scenes, String mode, String language,
             Vocabulary[] vocabulary) {
    Story(long id, String title, String subject, Scene[] scenes, String mode) {
        this(id, title, subject, scenes, mode, "en");
    }

    Story(long id, String title, String subject, Scene[] scenes, String mode, String language) {
        this(id, title, subject, scenes, mode, language, new Vocabulary[0]);
    }
    /** Serializes story data for the browser, history, and report. */
    String json() {
        StringBuilder words = new StringBuilder("[");
        for (int i = 0; i < vocabulary.length; i++) {
            if (i > 0) words.append(',');
            words.append(vocabulary[i].json());
        }
        words.append(']');
        return "{\"id\":" + id + ",\"title\":" + Json.quote(title) + ",\"subject\":" + Json.quote(subject)
                + ",\"mode\":" + Json.quote(mode) + ",\"language\":" + Json.quote(language)
                + ",\"vocabulary\":" + words
                + ",\"scenes\":[" + scenes[0].json() + ","
                + scenes[1].json() + "," + scenes[2].json() + "]}";
    }
}
