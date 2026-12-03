package storysprout;

/** Reports invalid drawing input that the browser can ask the storyteller to fix. */
final class InvalidDrawingException extends RuntimeException {
    InvalidDrawingException(String message) {
        super(message);
    }

    InvalidDrawingException(String message, Throwable cause) {
        super(message, cause);
    }
}
