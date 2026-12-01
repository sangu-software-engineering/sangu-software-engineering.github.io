import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordHasherTest {
    private final PasswordHasher hasher = new PasswordHasher();

    @Test
    void theSamePasswordGivesDifferentHashesBecauseOfTheSalt() {
        String first = hasher.hash("correct horse".toCharArray());
        String second = hasher.hash("correct horse".toCharArray());

        assertNotEquals(first, second);
    }

    @Test
    void theRightPasswordMatchesAndAWrongOneDoesNot() {
        String stored = hasher.hash("correct horse".toCharArray());

        assertTrue(hasher.matches("correct horse".toCharArray(), stored));
        assertFalse(hasher.matches("Correct horse".toCharArray(), stored));
    }

    @Test
    void theStoredTextDoesNotContainThePassword() {
        String stored = hasher.hash("correct horse".toCharArray());

        assertTrue(stored.startsWith("pbkdf2-sha256$600000$"));
        assertFalse(stored.contains("correct horse"));
    }
}
