package com.example.queuectl;

import java.sql.*;
import java.util.HashMap;
import java.util.Map;

public class ConfigStore {
    private final Connection conn;

    // FIXED CONSTRUCTOR
    public ConfigStore(Connection conn) throws SQLException {
        this.conn = conn;
        createTableIfNotExists();   // REQUIRED
    }

    public void ensureDefaults() throws Exception {
        setIfMissing("max-retries", "3");
        setIfMissing("backoff-base", "2");   // default exponential base
    }

    private void setIfMissing(String key, String defaultValue) throws Exception {
        String val = get(key);
        if (val == null) {
            set(key, defaultValue);
        }
    }

    public int getBackoffBase() throws Exception {
        return Integer.parseInt(get("backoff-base"));
    }

    public String get(String k) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT v FROM meta WHERE k=?")) {
            ps.setString(1, k);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString(1);
                return null;
            }
        }
    }

    // CREATE TABLE IF NOT EXISTS
    private void createTableIfNotExists() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute("""
                CREATE TABLE IF NOT EXISTS meta (
                    k VARCHAR PRIMARY KEY,
                    v VARCHAR
                )
            """);
        }
    }

    public void set(String k, String v) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "MERGE INTO meta (k,v) KEY(k) VALUES (?, ?)")) {
            ps.setString(1, k);
            ps.setString(2, v);
            ps.executeUpdate();
        }
    }

    public Map<String,String> all() throws SQLException {
        Map<String,String> m = new HashMap<>();
        try (Statement s = conn.createStatement();
             ResultSet rs = s.executeQuery("SELECT k, v FROM meta")) {
            while (rs.next()) {
                m.put(rs.getString(1), rs.getString(2));
            }
        }
        return m;
    }
}
