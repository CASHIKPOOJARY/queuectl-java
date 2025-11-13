package com.example.queuectl;

import java.sql.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class JobStore {
    private final Connection conn;
    public JobStore(Connection conn) throws SQLException {
        this.conn = conn;
        init();
    }
    private void init() throws SQLException {
        try (Statement s = conn.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS jobs (" +
                    "id VARCHAR PRIMARY KEY, command VARCHAR, state VARCHAR, attempts INT, max_retries INT, " +
                    "created_at TIMESTAMP, updated_at TIMESTAMP, next_run_at TIMESTAMP, last_error VARCHAR, exit_code INT)");
        }
    }

    public void enqueue(Job job) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO jobs (id,command,state,attempts,max_retries,created_at,updated_at,next_run_at) VALUES (?,?,?,?,?,?,?,?)")) {
            ps.setString(1, job.id);
            ps.setString(2, job.command);
            ps.setString(3, job.state.name());
            ps.setInt(4, job.attempts);
            ps.setInt(5, job.maxRetries);
            ps.setTimestamp(6, Timestamp.from(job.createdAt));
            ps.setTimestamp(7, Timestamp.from(job.updatedAt));
            ps.setTimestamp(8, Timestamp.from(job.nextRunAt));
            ps.executeUpdate();
        }
    }

    public Job get(String id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT id,command,state,attempts,max_retries,created_at,updated_at,next_run_at,last_error,exit_code FROM jobs WHERE id=?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return rowToJob(rs);
            }
        }
    }

    private Job rowToJob(ResultSet rs) throws SQLException {
        Job j = new Job();
        j.id = rs.getString("id");
        j.command = rs.getString("command");
        j.state = Job.State.valueOf(rs.getString("state"));
        j.attempts = rs.getInt("attempts");
        j.maxRetries = rs.getInt("max_retries");
        j.createdAt = rs.getTimestamp("created_at").toInstant();
        j.updatedAt = rs.getTimestamp("updated_at").toInstant();
        Timestamp next = rs.getTimestamp("next_run_at");
        j.nextRunAt = next == null ? null : next.toInstant();
        j.lastError = rs.getString("last_error");
        int ec = rs.getInt("exit_code");
        if (rs.wasNull()) j.exitCode = null; else j.exitCode = ec;
        return j;
    }

    public List<Job> listByState(Job.State state) throws SQLException {
        List<Job> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM jobs WHERE state=? ORDER BY created_at")) {
            ps.setString(1, state.name());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rowToJob(rs));
            }
        }
        return out;
    }

    /** Atomically claim a single eligible job for processing.
     *  Use SERIALIZABLE transaction to avoid conflicts.
     */
    public Job claimNextEligibleJob() throws SQLException {
        conn.setAutoCommit(false);
        try {
            // select a pending job with next_run_at <= now
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT id FROM jobs WHERE state='pending' AND (next_run_at IS NULL OR next_run_at<=?) ORDER BY created_at LIMIT 1 FOR UPDATE")) {
                ps.setTimestamp(1, Timestamp.from(Instant.now()));
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        conn.commit();
                        return null;
                    }
                    String id = rs.getString(1);
                    // update state => processing
                    try (PreparedStatement up = conn.prepareStatement(
                            "UPDATE jobs SET state='processing', updated_at=? WHERE id=?")) {
                        up.setTimestamp(1, Timestamp.from(Instant.now()));
                        up.setString(2, id);
                        up.executeUpdate();
                    }
                    conn.commit();
                    return get(id);
                }
            }
        } catch (SQLException ex) {
            conn.rollback();
            throw ex;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    public void updateAfterRun(Job j) throws SQLException {


        var ps = conn.prepareStatement(
                "UPDATE jobs SET command=?, state=?, attempts=?, maxRetries=?, " +
                        "createdAt=?, updatedAt=?, nextRunAt=?, lastError=?, exitCode=? " +
                        "WHERE id=?"
        );
        ps.setString(1, j.command);
        ps.setString(2, j.state.name());
        ps.setInt(3, j.attempts);
        ps.setInt(4, j.maxRetries);
        ps.setObject(5, j.createdAt);
        ps.setObject(6, j.updatedAt);
        ps.setObject(7, j.nextRunAt);
        ps.setString(8, j.lastError);
        ps.setObject(9, j.exitCode);
        ps.setString(10, j.id);
        ps.executeUpdate();
    }


    public void moveToPending(String id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE jobs SET state='pending', updated_at=? WHERE id=?")) {
            ps.setTimestamp(1, Timestamp.from(Instant.now()));
            ps.setString(2, id);
            ps.executeUpdate();
        }
    }

}
