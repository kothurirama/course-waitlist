package com.example.registration.cli;

import com.example.registration.CourseOffering;
import com.example.registration.InMemoryLearnerDirectory;
import com.example.registration.Learner;
import com.example.registration.Result;
import com.example.registration.Snapshot;
import com.example.registration.WaitlistService;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Minimal command-line front end for one offering. Reads commands from standard input.
 *
 * <pre>
 * Usage: java -jar course-waitlist.jar [--offering ID] [--capacity N] [--prereqs CODE,CODE]
 * Defaults: --offering CS201-F26 --capacity 2 --prereqs CS101
 * </pre>
 */
public final class WaitlistCli {

    private static final String HELP = """
            Commands:
              learner <id> [course,course,...]   add or replace a learner and their completed courses
              enroll <id>                        enroll a learner (or waitlist them if full)
              drop <id>                          drop a learner (promotes from the waitlist)
              show                               print enrolled learners and the waitlist
              help                               print this help
              quit                               exit""";

    private final InMemoryLearnerDirectory learners;
    private final WaitlistService service;

    public WaitlistCli(CourseOffering offering, InMemoryLearnerDirectory learners) {
        this.learners = learners;
        this.service = new WaitlistService(offering, learners);
    }

    public static void main(String[] args) throws IOException {
        CourseOffering offering;
        try {
            offering = parseOffering(args);
        } catch (IllegalArgumentException e) {
            System.err.println("Error: " + e.getMessage());
            System.exit(2);
            return;
        }
        PrintStream out = System.out;
        out.println("Offering " + offering.id() + ", capacity " + offering.capacity()
                + ", prerequisites " + offering.prerequisites() + ". Type 'help' for commands.");
        try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            new WaitlistCli(offering, new InMemoryLearnerDirectory()).run(in, out);
        }
    }

    /** Process commands until 'quit' or end of input. */
    public void run(BufferedReader in, PrintStream out) throws IOException {
        String line;
        while ((line = in.readLine()) != null) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (!handle(line, out)) {
                return;
            }
        }
    }

    /** @return false when the CLI should exit */
    boolean handle(String line, PrintStream out) {
        String[] parts = line.split("\\s+");
        String command = parts[0].toLowerCase();
        switch (command) {
            case "quit", "exit" -> {
                return false;
            }
            case "help" -> out.println(HELP);
            case "show" -> print(service.snapshot(), out);
            case "enroll" -> print(service.enroll(arg(parts, 1)), out);
            case "drop" -> print(service.drop(arg(parts, 1)), out);
            case "learner" -> saveLearner(parts, out);
            default -> out.println("Unknown command '" + parts[0] + "'. Type 'help'.");
        }
        return true;
    }

    private void saveLearner(String[] parts, PrintStream out) {
        String id = arg(parts, 1);
        if (id == null) {
            out.println("Usage: learner <id> [course,course,...]");
            return;
        }
        Set<String> courses = parts.length > 2 ? csv(parts[2]) : Set.of();
        learners.save(new Learner(id, courses));
        out.println("SAVED learner " + id + " completed " + courses.stream().sorted().toList());
    }

    private static void print(Result result, PrintStream out) {
        out.println(result.outcome() + ": " + result.message());
    }

    private static void print(Snapshot snapshot, PrintStream out) {
        out.println("Enrolled (" + snapshot.enrolled().size() + "/" + snapshot.capacity() + "): "
                + snapshot.enrolled());
        out.println("Waitlist (" + snapshot.waitlist().size() + "): " + snapshot.waitlist());
    }

    private static String arg(String[] parts, int index) {
        return parts.length > index ? parts[index] : null;
    }

    static CourseOffering parseOffering(String[] args) {
        String id = "CS201-F26";
        int capacity = 2;
        Set<String> prereqs = Set.of("CS101");
        for (int i = 0; i < args.length; i++) {
            String flag = args[i];
            if (i + 1 >= args.length) {
                throw new IllegalArgumentException("Missing value for " + flag);
            }
            String value = args[++i];
            switch (flag) {
                case "--offering" -> id = value;
                case "--capacity" -> {
                    try {
                        capacity = Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("Capacity must be a number, was " + value);
                    }
                }
                case "--prereqs" -> prereqs = value.equals("-") ? Set.of() : csv(value);
                default -> throw new IllegalArgumentException("Unknown option " + flag);
            }
        }
        return new CourseOffering(id, capacity, prereqs);
    }

    private static Set<String> csv(String value) {
        return Arrays.stream(value.split(","))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }
}
