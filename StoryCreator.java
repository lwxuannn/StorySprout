package storysprout;

/** Common interface for interchangeable story creation strategies. */
abstract class StoryCreator {
    record Result(Story story, String reply) {}

    /** Creates three scenes for the given drawing. */
    abstract Result create(long id, Drawing drawing) throws AIServiceException;
}
