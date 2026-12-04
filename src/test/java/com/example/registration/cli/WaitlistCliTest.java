package com.example.registration.cli;

import com.example.registration.CourseOffering;
import com.example.registration.InMemoryLearnerDirectory;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaitlistCliTest {

    @Test
    void scriptedSessionShowsEnrollWaitlistDropAndPromotion() throws Exception {
        String script = """
                learner L1 CS101
                learner L2 CS101
                learner L3
                enroll L1
                enroll L2
                enroll L3
                drop L1
                show
                quit
                drop L2
                """;

        String output = run(new CourseOffering("CS201-F26", 1, Set.of("CS101")), script);

        assertTrue(output.contains("ENROLLED: L1 enrolled"), output);
        assertTrue(output.contains("WAITLISTED: CS201-F26 is full; L2 is waitlisted at position 1"), output);
        assertTrue(output.contains("REJECTED_PREREQUISITE: L3 is missing prerequisites [CS101]"), output);
        assertTrue(output.contains("DROPPED: L1 dropped; promoted [L2]"), output);
        assertTrue(output.contains("Enrolled (1/1): [L2]"), output);
        assertTrue(!output.contains("L2 dropped"), "nothing runs after quit");
    }

    @Test
    void unknownCommandIsReportedNotFatal() throws Exception {
        String output = run(new CourseOffering("CS201-F26", 1, Set.of()), "frobnicate\nshow\n");

        assertTrue(output.contains("Unknown command 'frobnicate'"), output);
        assertTrue(output.contains("Enrolled (0/1): []"), output);
    }

    @Test
    void parsesOfferingOptionsAndRejectsBadValues() {
        CourseOffering offering = WaitlistCli.parseOffering(
                new String[] {"--offering", "CS9", "--capacity", "3", "--prereqs", "A,B"});
        assertEquals(new CourseOffering("CS9", 3, Set.of("A", "B")), offering);

        assertEquals(Set.of(), WaitlistCli.parseOffering(new String[] {"--prereqs", "-"}).prerequisites());
        assertThrows(IllegalArgumentException.class, () -> WaitlistCli.parseOffering(new String[] {"--capacity", "x"}));
        assertThrows(IllegalArgumentException.class, () -> WaitlistCli.parseOffering(new String[] {"--capacity", "0"}));
        assertThrows(IllegalArgumentException.class, () -> WaitlistCli.parseOffering(new String[] {"--bogus", "1"}));
    }

    private static String run(CourseOffering offering, String script) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            new WaitlistCli(offering, new InMemoryLearnerDirectory())
                    .run(new BufferedReader(new StringReader(script)), out);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }
}
