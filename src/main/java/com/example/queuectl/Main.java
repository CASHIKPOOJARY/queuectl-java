package com.example.queuectl;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.List;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.Callable;

@Command(
        name = "queuectl",
        mixinStandardHelpOptions = true,
        subcommands = {
                Main.Enqueue.class,
                Main.WorkerCmd.class,
                Main.Status.class,
                Main.ListCmd.class,
                Main.DLQ.class,
                Main.ConfigCmd.class
        }
)
public class Main implements Runnable {

    @Option(names = {"-d", "--db"}, description = "DB file (H2). Default: ./queuectl-db")
    String dbFile = "queuectl-db";

    public static void main(String[] args) {
        new CommandLine(new Main()).execute(args);
    }

    @Override
    public void run() {
        System.out.println("queuectl - run 'queuectl --help' for commands");
    }

    /* ============================================================
                 ObjectMapper with ISO date support
     ============================================================ */
    static com.fasterxml.jackson.databind.ObjectMapper om() {
        return new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /* ============================================================
                      Database connection
     ============================================================ */
    static Connection openConn(String dbFile) throws Exception {
        File f = new File(dbFile);

        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();

        String url = "jdbc:h2:file:" + f.getAbsolutePath() + ";AUTO_SERVER=TRUE";
        return DriverManager.getConnection(url, "sa", "");
    }

    /* ============================================================
                          ENQUEUE
     ============================================================ */
    @Command(name = "enqueue", description = "enqueue a job")
    static class Enqueue implements Callable<Integer> {

        @Parameters(index = "0", description = "Raw command or JSON job payload")
        String payload;

        @Option(names = "--max-retries", defaultValue = "3")
        int maxRetries;

        @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
        String dbFile;

        @Override
        public Integer call() throws Exception {
            Connection conn = Main.openConn(dbFile);
            JobStore store = new JobStore(conn);

            String id = UUID.randomUUID().toString();

            var mapper = Main.om();

            if (payload.trim().startsWith("{")) {
                Job j = mapper.readValue(payload, Job.class);

                if (j.id == null) j.id = id;
                if (j.command == null)
                    throw new IllegalArgumentException("JSON job must include command");
                if (j.maxRetries == 0) j.maxRetries = maxRetries;

                j.createdAt = Instant.now();
                j.updatedAt = j.createdAt;
                if (j.nextRunAt == null) j.nextRunAt = Instant.now();

                store.enqueue(j);
                System.out.println("Enqueued job " + j.id);
            } else {
                Job j = new Job(id, payload, maxRetries);
                store.enqueue(j);
                System.out.println("Enqueued job " + j.id);
            }

            conn.close();
            return 0;
        }
    }

    /* ============================================================
                           WORKER
     ============================================================ */
    @Command(name = "worker", subcommands = {WorkerCmd.Start.class, WorkerCmd.Stop.class})
    static class WorkerCmd {

        @Command(name = "start", description = "start workers")
        static class Start implements Callable<Integer> {

            @Option(names = "--count", defaultValue = "1")
            int count;

            @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
            String dbFile;

            @Override
            public Integer call() throws Exception {
                Connection conn = Main.openConn(dbFile);
                JobStore store = new JobStore(conn);
                ConfigStore cfg = new ConfigStore(conn);
                cfg.ensureDefaults();

                WorkerPool pool = new WorkerPool(store, cfg, count);

                Runtime.getRuntime().addShutdownHook(new Thread(pool::stopAndAwait));

                System.out.println("Starting " + count + " workers. Press ENTER to stop.");
                pool.start();

                new Scanner(System.in).nextLine();

                System.out.println("Stopping workers...");
                pool.stopAndAwait();

                conn.close();
                return 0;
            }
        }

        @Command(name = "stop", description = "Workers stop automatically when you press ENTER in 'worker start'")
        static class Stop implements Callable<Integer> {
            @Override
            public Integer call() {
                System.out.println("Use ENTER in worker start to stop.");
                return 0;
            }
        }
    }

    /* ============================================================
                            STATUS
     ============================================================ */
    @Command(name = "status")
    static class Status implements Callable<Integer> {

        @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
        String dbFile;

        @Override
        public Integer call() throws Exception {
            var conn = Main.openConn(dbFile);
            var store = new JobStore(conn);

            System.out.println("Pending: " + store.listByState(Job.State.pending).size());
            System.out.println("Processing: " + store.listByState(Job.State.processing).size());
            System.out.println("Completed: " + store.listByState(Job.State.completed).size());
            System.out.println("Dead: " + store.listByState(Job.State.dead).size());

            conn.close();
            return 0;
        }
    }

    /* ============================================================
                            LIST
     ============================================================ */
    @Command(name = "list")
    static class ListCmd implements Callable<Integer> {

        @Option(names = "--state", defaultValue = "pending")
        String state;

        @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
        String dbFile;

        @Override
        public Integer call() throws Exception {
            Connection conn = Main.openConn(dbFile);
            JobStore store = new JobStore(conn);

            Job.State s = Job.State.valueOf(state);

            var mapper = Main.om();

            for (Job j : store.listByState(s)) {
                System.out.println(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(j));
            }

            conn.close();
            return 0;
        }
    }

    /* ============================================================
                             DLQ
     ============================================================ */
    @Command(name = "dlq", subcommands = {DLQ.List.class, DLQ.Retry.class})
    static class DLQ {

        @Command(name = "list")
        static class List implements Callable<Integer> {

            @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
            String dbFile;

            @Override
            public Integer call() throws Exception {
                var conn = Main.openConn(dbFile);
                var store = new JobStore(conn);

                var mapper = Main.om();

                for (Job j : store.listByState(Job.State.dead)) {
                    System.out.println(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(j));
                }

                conn.close();
                return 0;
            }
        }

        @Command(name = "retry")
        static class Retry implements Callable<Integer> {

            @Parameters(index = "0")
            String id;

            @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
            String dbFile;

            @Override
            public Integer call() throws Exception {
                var conn = Main.openConn(dbFile);
                var store = new JobStore(conn);

                Job j = store.get(id);

                if (j == null) {
                    System.out.println("Job not found");
                    conn.close();
                    return 1;
                }

                if (j.state != Job.State.dead) {
                    System.out.println("Job is not in DLQ");
                    conn.close();
                    return 1;
                }

                j.state = Job.State.pending;
                j.attempts = 0;
                j.updatedAt = Instant.now();
                j.nextRunAt = Instant.now();

                store.updateAfterRun(j);

                System.out.println("Moved to pending: " + id);

                conn.close();
                return 0;
            }
        }
    }

    /* ============================================================
                             CONFIG
     ============================================================ */
    @Command(name = "config", subcommands = {ConfigCmd.Set.class, ConfigCmd.Get.class})
    static class ConfigCmd {

        @Command(name = "set")
        static class Set implements Callable<Integer> {

            @Parameters(index = "0") String key;
            @Parameters(index = "1") String value;

            @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
            String dbFile;

            @Override
            public Integer call() throws Exception {
                var conn = Main.openConn(dbFile);
                var cfg = new ConfigStore(conn);
                cfg.ensureDefaults();

                cfg.set(key, value);

                System.out.println("set " + key + "=" + value);

                conn.close();
                return 0;
            }
        }

        @Command(name = "get")
        static class Get implements Callable<Integer> {

            @Option(names = {"-d", "--db"}, defaultValue = "queuectl-db")
            String dbFile;

            @Override
            public Integer call() throws Exception {
                var conn = Main.openConn(dbFile);
                var cfg = new ConfigStore(conn);
                cfg.ensureDefaults();

                System.out.println(cfg.all());

                conn.close();
                return 0;
            }
        }
    }
}
