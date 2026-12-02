package storysprout;

/** The AI provider is unavailable or supplied an unusable reply. */
final class AIServiceException extends Exception {
    AIServiceException(String message) { super(message); }
    AIServiceException(String message, Throwable cause) { super(message, cause); }
}
