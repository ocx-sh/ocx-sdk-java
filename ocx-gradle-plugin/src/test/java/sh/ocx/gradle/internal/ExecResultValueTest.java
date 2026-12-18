package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import org.junit.jupiter.api.Test;
import sh.ocx.gradle.OcxToolException;

/** The value a tool run returns: Gradle compares a recomputed result with the stored one by content. */
class ExecResultValueTest {
    @Test
    void resultsOfOneExitValueAreEqualAndHashAlike() {
        ExecResultValue first = new ExecResultValue(3);
        ExecResultValue second = new ExecResultValue(3);

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
    }

    @Test
    void resultsOfDifferentExitValuesDiffer() {
        assertNotEquals(new ExecResultValue(0), new ExecResultValue(1));
        assertNotEquals(new ExecResultValue(0), "0");
    }

    @Test
    void theExitValueIsReadThroughBothAccessors() {
        ExecResultValue result = new ExecResultValue(7);

        assertEquals(7, result.exitValue());
        assertEquals(7, result.getExitValue());
    }

    @Test
    void aResultSurvivesASerializationRoundTrip() throws IOException, ClassNotFoundException {
        ExecResultValue result = new ExecResultValue(42);
        assertTrue(Serializable.class.isAssignableFrom(ExecResultValue.class));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(result);
        }
        Object copy;
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = in.readObject();
        }

        assertEquals(result, copy);
        assertEquals(result.hashCode(), copy.hashCode());
    }

    @Test
    void aNormalExitValueReturnsTheResultAndAnyOtherThrows() {
        ExecResultValue ok = new ExecResultValue(0);

        assertSame(ok, ok.assertNormalExitValue());
        OcxToolException failed =
                assertThrows(
                        OcxToolException.class,
                        () -> new ExecResultValue(5).assertNormalExitValue());
        assertEquals(5, failed.getExitValue());
    }

    @Test
    void theFailureOfAResultNamesNoToolAndItsMessageHasNoEmptyName() {
        OcxToolException failed =
                assertThrows(
                        OcxToolException.class,
                        () -> new ExecResultValue(3).assertNormalExitValue());

        assertEquals("", failed.getExecutable());
        assertEquals("", failed.getToolDisplayName());
        assertEquals("The tool finished with non-zero exit value 3.", failed.getMessage());
    }
}
