package exception;

/**
 * Custom checked exception thrown when negative electricity units are entered.
 */
public class InvalidUnitException extends Exception {

    /**
     * Constructs an InvalidUnitException with a descriptive error message.
     *
     * @param message explanation of the invalid unit error
     */
    public InvalidUnitException(String message) {
        super(message); // Pass message to parent Exception class
    }
}
