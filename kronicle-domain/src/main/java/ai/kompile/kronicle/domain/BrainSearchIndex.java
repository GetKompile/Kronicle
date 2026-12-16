package ai.kompile.kronicle.domain;

import ai.kompile.kronicle.domain.BrainModels.BrainEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Embedded SQLite FTS5 incremental search index for large personal archives.
 * Uses porter stemming and weighted BM25 ranking across title, content, tags,
 * people, and topics, with graceful fallback if native SQLite is unavailable.
 */
public final class BrainSearchIndex {
    private static final Logger LOG = LoggerFactory.getLogger(BrainSearchIndex.class);

    public record FtsHit(String entryId, double bm25Score) {}

    private final Path dbPath;
    private final boolean available;

    public BrainSearchIndex(Path dbPath) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
        this.available = initSchema();
    }

    public boolean isAvailable() {
        return available;
    }

    public Path dbPath() {
        return dbPath;
    }

    private boolean initSchema() {
        try {
            Files.createDirectories(dbPath.getParent());
            try (Connection conn = connect(); Statement st = conn.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("PRAGMA synchronous=NORMAL");
                st.execute("""
                        CREATE VIRTUAL TABLE IF NOT EXISTS entries_fts USING fts5(
                            entry_id UNINDEXED,
                            title,
                            content,
                            tags,
                            people,
                            topics,
                            tokenize='porter unicode61'
                        )
                        """);
            }
            return true;
        } catch (Exception e) {
            LOG.warn("SQLite FTS5 unavailable at {} — falling back to in-memory lexical scoring: {}", dbPath, e.getMessage());
            return false;
        }
    }

    public synchronized void upsert(BrainEntry entry) {
        if (!available || entry == null) return;
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (PreparedStatement del = conn.prepareStatement("DELETE FROM entries_fts WHERE entry_id = ?");
                 PreparedStatement ins = conn.prepareStatement(
                         "INSERT INTO entries_fts(entry_id, title, content, tags, people, topics) VALUES (?, ?, ?, ?, ?, ?)")) {
                del.setString(1, entry.id());
                del.executeUpdate();
                bindInsert(ins, entry);
                ins.executeUpdate();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            LOG.warn("SQLite FTS5 upsert failed for {}: {}", entry.id(), e.getMessage());
        }
    }

    public synchronized void rebuildIfOutOfSync(Collection<BrainEntry> entries) {
        if (!available) return;
        try (Connection conn = connect(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM entries_fts")) {
            int indexed = rs.next() ? rs.getInt(1) : 0;
            if (indexed == entries.size()) {
                return;
            }
        } catch (SQLException e) {
            LOG.warn("SQLite FTS5 count check failed: {}", e.getMessage());
            return;
        }
        rebuildAll(entries);
    }

    public synchronized void rebuildAll(Collection<BrainEntry> entries) {
        if (!available) return;
        try (Connection conn = connect()) {
            conn.setAutoCommit(false);
            try (Statement st = conn.createStatement();
                 PreparedStatement ins = conn.prepareStatement(
                         "INSERT INTO entries_fts(entry_id, title, content, tags, people, topics) VALUES (?, ?, ?, ?, ?, ?)")) {
                st.execute("DELETE FROM entries_fts");
                for (BrainEntry e : entries) {
                    bindInsert(ins, e);
                    ins.addBatch();
                }
                ins.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            LOG.warn("SQLite FTS5 rebuild failed: {}", e.getMessage());
        }
    }

    /**
     * Queries FTS5 with safe OR-tokenized terms and returns positive relevance scores
     * (higher is better, normalized from SQLite's negative BM25 score).
     */
    public synchronized Map<String, Double> search(Set<String> tokens, int limit) {
        Map<String, Double> scores = new LinkedHashMap<>();
        if (!available || tokens == null || tokens.isEmpty()) {
            return scores;
        }
        String ftsQuery = buildSafeFtsQuery(tokens);
        if (ftsQuery.isBlank()) {
            return scores;
        }
        int cap = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 500));
        String sql = """
                SELECT entry_id, bm25(entries_fts, 0.0, 4.0, 1.0, 2.5, 2.0, 1.5) AS rank
                FROM entries_fts
                WHERE entries_fts MATCH ?
                ORDER BY rank ASC
                LIMIT ?
                """;
        List<FtsHit> hits = new ArrayList<>();
        try (Connection conn = connect(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ftsQuery);
            ps.setInt(2, cap);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    // SQLite bm25() is negative; more negative = stronger match
                    double magnitude = Math.max(0.01, -rs.getDouble("rank"));
                    hits.add(new FtsHit(rs.getString("entry_id"), magnitude));
                }
            }
        } catch (SQLException e) {
            LOG.warn("SQLite FTS5 search failed for [{}]: {}", ftsQuery, e.getMessage());
            return scores;
        }

        double maxMag = hits.stream().mapToDouble(FtsHit::bm25Score).max().orElse(1.0);
        for (FtsHit hit : hits) {
            double normalized = Math.min(1.0, (hit.bm25Score() / Math.max(maxMag, 0.01)) * 0.95);
            scores.put(hit.entryId(), normalized);
        }
        return scores;
    }

    public synchronized int indexedCount() {
        if (!available) return 0;
        try (Connection conn = connect(); Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM entries_fts")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + dbPath);
    }

    private static void bindInsert(PreparedStatement ins, BrainEntry e) throws SQLException {
        ins.setString(1, e.id());
        ins.setString(2, safe(e.title()));
        ins.setString(3, safe(e.content()));
        ins.setString(4, String.join(" ", e.tags()));
        ins.setString(5, String.join(" ", e.people()));
        ins.setString(6, String.join(" ", e.topics()));
    }

    private static String buildSafeFtsQuery(Set<String> tokens) {
        List<String> terms = new ArrayList<>();
        for (String tok : tokens) {
            String clean = tok.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            if (clean.length() >= 2) {
                terms.add("\"" + clean + "\"*");
            }
            if (terms.size() >= 18) break;
        }
        return String.join(" OR ", terms);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
