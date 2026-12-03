package storysprout;

/** Builds a gentle offline fallback story that runs without any AI connection. */
final class OfflineStoryCreator extends StoryCreator {
    @Override
    Result create(long id, Drawing drawing) {
        return new Result(new Story(id, "The Doodle and the Lost Star", "Magic doodle", new Scene[] {
            new Scene("meadow", "\u2728", "Your doodle woke up in a field and found a tiny star in the grass."),
            new Scene("ocean", "\ud83d\udc1a", "At the beach, a shell sang and showed them the way."),
            new Scene("night", "\ud83c\udf1f", "The star found its way home and blinked to say thanks.")
        }, "offline", "en", new Vocabulary[] {
            new Vocabulary("field", "A big open place.", "field", "padang rumput", "草地"),
            new Vocabulary("beach", "Land by the sea.", "beach", "tepi pantai", "岸边"),
            new Vocabulary("blinked", "Went on and off quickly.", "blinked", "berkelip-kelip", "闪烁")
        }), "");
    }

    /** Returns an example for children who want to see the player first. */
    Story sample() {
        return new Story(0, "Ali's Little Wish", "Star", new Scene[] {
            new Scene("night", "\ud83c\udf1f", "Ali was a little star who wanted to see a flower."),
            new Scene("meadow", "\ud83c\udf3b", "A tiny bug lit the way to a field of flowers."),
            new Scene("night", "\u2b50", "Ali flew home and shared his light with the flowers below.")
        }, "sample", "en", new Vocabulary[] {
            new Vocabulary("flower", "A colourful part of a plant.", "flower", "bunga", "花"),
            new Vocabulary("bug", "A small insect.", "bug", "serangga", "小虫"),
            new Vocabulary("light", "What helps us see.", "light", "cahaya", "光")
        });
    }
}
