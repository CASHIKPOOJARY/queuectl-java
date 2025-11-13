package com.example.queuectl;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.logging.Logger;

public class WorkerPool {
    private final JobStore store;
    private final ConfigStore cfg;

    private final ScheduledExecutorService poller =
            Executors.newSingleThreadScheduledExecutor();

    private final ExecutorService workers;
    private final List<Future<?>> running = new ArrayList<>();

    private volatile boolean runningFlag = false;

    private static final Logger log = Logger.getLogger("WorkerPool");

    public WorkerPool(JobStore store, ConfigStore cfg, int workerCount) {
        this.store = store;
        this.cfg = cfg;
        this.workers = Executors.newFixedThreadPool(workerCount);
    }

    public void start() {
        runningFlag = true;
        poller.scheduleAtFixedRate(this::pollAndDispatch, 0, 1, TimeUnit.SECONDS);
    }

    private void pollAndDispatch() {
        if (!runningFlag) return;
        try {
            Job j = store.claimNextEligibleJob();
            if (j == null) return;

            Future<?> f = workers.submit(() -> processJob(j));

            synchronized (running) {
                running.add(f);
            }

        } catch (SQLException e) {
            log.warning("DB error while claiming job: " + e.getMessage());
        }
    }

    public void stopAndAwait() {
        runningFlag = false;

        poller.shutdown();
        workers.shutdown();

        try {
            if (!workers.awaitTermination(60, TimeUnit.SECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException e) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // ============================================================
    //                   JOB EXECUTION LOGIC
    // ============================================================

    private void processJob(Job job) {
        try {
            log.info("Processing job " + job.id + " : " + job.command);

            // Execute command
            ProcessBuilder pb = new ProcessBuilder(shellCommand(job.command));
            pb.redirectErrorStream(true);
            Process p = pb.start();

            int exit = p.waitFor();

            job.attempts += 1;
            job.exitCode = exit;
            job.updatedAt = Instant.now();

            if (exit == 0) {
                // SUCCESS
                job.state = Job.State.completed;
                job.lastError = null;
                job.nextRunAt = null;

            } else {
                // FAILURE
                job.lastError = "exitCode=" + exit;

                if (job.attempts > job.maxRetries) {
                    // RETRIES EXHAUSTED → DEAD
                    job.state = Job.State.dead;

                } else {
                    // RETRYABLE FAILURE → FAILED
                    job.state = Job.State.failed;

                    // compute exponential backoff delay
                    int base = Integer.parseInt(cfg.get("backoff-base"));
                    long delay = (long) Math.pow(base, job.attempts);

                    job.nextRunAt = Instant.now().plusSeconds(delay);

                    // After marking failed, job is moved back to pending automatically
                    // by the scheduler based on nextRunAt
                    job.state = Job.State.pending;
                }
            }

            store.updateAfterRun(job);
            log.info("Finished job " + job.id +
                    " state=" + job.state +
                    " attempts=" + job.attempts);

        } catch (Exception ex) {

            // Unexpected error — handle similar to failed execution
            try {
                job.attempts += 1;
                job.updatedAt = Instant.now();
                job.lastError = ex.getMessage();

                if (job.attempts > job.maxRetries) {
                    job.state = Job.State.dead;

                } else {
                    job.state = Job.State.pending;
                    int base = Integer.parseInt(cfg.get("backoff-base"));
                    long delay = (long) Math.pow(base, job.attempts);
                    job.nextRunAt = Instant.now().plusSeconds(delay);
                }

                store.updateAfterRun(job);

            } catch (SQLException se) {
                log.warning("Failed to record job failure: " + se.getMessage());
            }
        }
    }

    private String[] shellCommand(String command) {
        String os = System.getProperty("os.name").toLowerCase();

        if (os.contains("win")) {
            return new String[]{"cmd.exe", "/c", command};
        } else {
            return new String[]{"/bin/sh", "-c", command};
        }
    }
}
