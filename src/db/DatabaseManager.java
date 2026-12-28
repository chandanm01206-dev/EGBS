package db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import model.Consumer;
import model.ConsumerType;
import model.ElectricityBill;

/**
 * SQLite persistence layer for consumers and electricity bills.
 * Ensures schema initialization, foreign key enforcement, and thread/process-safe access.
 */
public class DatabaseManager {
    private static final String DEFAULT_DB_PATH = "data/ebgs.db";
    private final Path dbPath;
    private final String jdbcUrl;

    public DatabaseManager() {
        this(resolveConfiguredPath());
    }

    public DatabaseManager(Path dbPath) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.dbPath;
        initializeDatabase();
    }

    private static Path resolveConfiguredPath() {
        String propPath = System.getProperty("ebgs.db.path");
        if (propPath != null && !propPath.trim().isEmpty()) {
            return Paths.get(propPath.trim());
        }
        String envPath = System.getenv("EBGS_DB_PATH");
        if (envPath != null && !envPath.trim().isEmpty()) {
            return Paths.get(envPath.trim());
        }
        Path nestedProject = Paths.get("EGBS - Copy", "src");
        if (!Files.isDirectory(Paths.get("src")) && Files.isDirectory(nestedProject)) {
            return Paths.get("EGBS - Copy", DEFAULT_DB_PATH);
        }
        return Paths.get(DEFAULT_DB_PATH);
    }

    public String getDbPath() {
        return dbPath.toString();
    }

    private Connection openConnection() throws SQLException {
        Connection conn = DriverManager.getConnection(jdbcUrl);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON;");
            stmt.execute("PRAGMA busy_timeout = 5000;");
        }
        return conn;
    }

    private void initializeDatabase() {
        try {
            Path parent = dbPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create database directory for " + dbPath, e);
        }

        try (Connection conn = openConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA journal_mode = WAL;");
            stmt.execute(
                "CREATE TABLE IF NOT EXISTS consumers ("
                + "id INTEGER PRIMARY KEY, "
                + "name TEXT NOT NULL, "
                + "meter_number TEXT NOT NULL, "
                + "consumer_type TEXT NOT NULL CHECK (consumer_type IN ('DOMESTIC', 'COMMERCIAL')), "
                + "created_at TEXT NOT NULL DEFAULT (datetime('now', 'localtime')), "
                + "updated_at TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))"
                + ");"
            );
            stmt.execute(
                "CREATE TABLE IF NOT EXISTS electricity_bills ("
                + "consumer_id INTEGER PRIMARY KEY, "
                + "units_consumed INTEGER, "
                + "energy_charge REAL, "
                + "fixed_charge REAL, "
                + "bill_amount REAL, "
                + "calculated_at TEXT, "
                + "updated_at TEXT NOT NULL DEFAULT (datetime('now', 'localtime')), "
                + "FOREIGN KEY (consumer_id) REFERENCES consumers(id) ON DELETE CASCADE"
                + ");"
            );
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_consumers_meter ON consumers(meter_number);");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_consumers_type ON consumers(consumer_type);");
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to initialize SQLite database at " + dbPath, e);
        }
    }

    /**
     * Loads all registered consumers and their associated bill records ordered by consumer ID.
     */
    public List<ElectricityBill> loadAllBills() {
        String sql =
            "SELECT c.id, c.name, c.meter_number, c.consumer_type, "
            + "b.units_consumed, b.bill_amount, "
            + "COALESCE(b.updated_at, c.updated_at) AS updated_at, b.calculated_at "
            + "FROM consumers c "
            + "LEFT JOIN electricity_bills b ON c.id = b.consumer_id "
            + "ORDER BY c.id ASC";

        List<ElectricityBill> list = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRowToBill(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load consumers from SQLite database", e);
        }
    }

    /**
     * Looks up a single consumer and bill record by consumer ID.
     */
    public ElectricityBill findBillByConsumerId(int consumerId) {
        String sql =
            "SELECT c.id, c.name, c.meter_number, c.consumer_type, "
            + "b.units_consumed, b.bill_amount, "
            + "COALESCE(b.updated_at, c.updated_at) AS updated_at, b.calculated_at "
            + "FROM consumers c "
            + "LEFT JOIN electricity_bills b ON c.id = b.consumer_id "
            + "WHERE c.id = ?";

        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, consumerId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRowToBill(rs);
                }
                return null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to query consumer ID " + consumerId, e);
        }
    }

    /**
     * Inserts a new consumer and creates its empty bill row inside a transaction.
     */
    public void insertConsumer(Consumer consumer) {
        String insertConsumerSql =
            "INSERT INTO consumers (id, name, meter_number, consumer_type, created_at, updated_at) "
            + "VALUES (?, ?, ?, ?, datetime('now', 'localtime'), datetime('now', 'localtime'))";
        String insertBillSql =
            "INSERT INTO electricity_bills (consumer_id, units_consumed, energy_charge, fixed_charge, bill_amount, calculated_at, updated_at) "
            + "VALUES (?, NULL, NULL, NULL, NULL, NULL, datetime('now', 'localtime'))";

        try (Connection conn = openConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement psConsumer = conn.prepareStatement(insertConsumerSql);
                 PreparedStatement psBill = conn.prepareStatement(insertBillSql)) {
                psConsumer.setInt(1, consumer.getId());
                psConsumer.setString(2, consumer.getName());
                psConsumer.setString(3, consumer.getMeterNumber());
                psConsumer.setString(4, consumer.getConsumerType().name());
                psConsumer.executeUpdate();

                psBill.setInt(1, consumer.getId());
                psBill.executeUpdate();

                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to insert consumer ID " + consumer.getId(), e);
        }
    }

    /**
     * Updates consumer metadata; clears stale calculated bill fields if tariff type changed.
     */
    public boolean updateConsumer(Consumer consumer, boolean typeChanged) {
        String updateConsumerSql =
            "UPDATE consumers SET name = ?, meter_number = ?, consumer_type = ?, "
            + "updated_at = datetime('now', 'localtime') WHERE id = ?";
        String resetBillSql =
            "UPDATE electricity_bills SET energy_charge = NULL, fixed_charge = NULL, "
            + "bill_amount = NULL, calculated_at = NULL, updated_at = datetime('now', 'localtime') "
            + "WHERE consumer_id = ?";

        try (Connection conn = openConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement psUpdate = conn.prepareStatement(updateConsumerSql)) {
                psUpdate.setString(1, consumer.getName());
                psUpdate.setString(2, consumer.getMeterNumber());
                psUpdate.setString(3, consumer.getConsumerType().name());
                psUpdate.setInt(4, consumer.getId());
                int affected = psUpdate.executeUpdate();
                if (affected == 0) {
                    conn.rollback();
                    return false;
                }
                if (typeChanged) {
                    try (PreparedStatement psReset = conn.prepareStatement(resetBillSql)) {
                        psReset.setInt(1, consumer.getId());
                        psReset.executeUpdate();
                    }
                }
                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to update consumer ID " + consumer.getId(), e);
        }
    }

    /**
     * Deletes a consumer by ID (cascade deletes their electricity_bills row).
     */
    public boolean deleteConsumer(int consumerId) {
        String sql = "DELETE FROM consumers WHERE id = ?";
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, consumerId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to delete consumer ID " + consumerId, e);
        }
    }

    /**
     * Persists electricity usage units and clears any previously calculated bill amount.
     */
    public void saveUsage(int consumerId, int units) {
        String sql =
            "INSERT INTO electricity_bills (consumer_id, units_consumed, energy_charge, fixed_charge, bill_amount, calculated_at, updated_at) "
            + "VALUES (?, ?, NULL, NULL, NULL, NULL, datetime('now', 'localtime')) "
            + "ON CONFLICT(consumer_id) DO UPDATE SET "
            + "units_consumed = excluded.units_consumed, "
            + "energy_charge = NULL, "
            + "fixed_charge = NULL, "
            + "bill_amount = NULL, "
            + "calculated_at = NULL, "
            + "updated_at = datetime('now', 'localtime')";

        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, consumerId);
            ps.setInt(2, units);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to save usage for consumer ID " + consumerId, e);
        }
    }

    /**
     * Persists calculated bill charges and timestamp for a consumer.
     */
    public void saveCalculatedBill(ElectricityBill bill) {
        String sql =
            "INSERT INTO electricity_bills (consumer_id, units_consumed, energy_charge, fixed_charge, bill_amount, calculated_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, datetime('now', 'localtime'), datetime('now', 'localtime')) "
            + "ON CONFLICT(consumer_id) DO UPDATE SET "
            + "units_consumed = excluded.units_consumed, "
            + "energy_charge = excluded.energy_charge, "
            + "fixed_charge = excluded.fixed_charge, "
            + "bill_amount = excluded.bill_amount, "
            + "calculated_at = datetime('now', 'localtime'), "
            + "updated_at = datetime('now', 'localtime')";

        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bill.getConsumer().getId());
            if (bill.getUnitsConsumed() != null) {
                ps.setInt(2, bill.getUnitsConsumed());
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            if (bill.getBillAmount() != null) {
                double fixedCharge = bill.getFixedCharge();
                double total = bill.getBillAmount();
                double energyCharge = total - fixedCharge;
                ps.setDouble(3, energyCharge);
                ps.setDouble(4, fixedCharge);
                ps.setDouble(5, total);
            } else {
                ps.setNull(3, Types.REAL);
                ps.setNull(4, Types.REAL);
                ps.setNull(5, Types.REAL);
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(
                "Failed to save calculated bill for consumer ID " + bill.getConsumer().getId(), e
            );
        }
    }

    /**
     * Returns the next available positive consumer ID (MAX(id) + 1).
     */
    public int getNextConsumerId() {
        String sql = "SELECT COALESCE(MAX(id), 0) + 1 AS next_id FROM consumers";
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt("next_id") : 1;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to compute next consumer ID", e);
        }
    }

    /**
     * Runs a lightweight query to verify SQLite connectivity.
     */
    public boolean isHealthy() {
        try (Connection conn = openConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT 1")) {
            return rs.next() && rs.getInt(1) == 1;
        } catch (SQLException e) {
            return false;
        }
    }

    private ElectricityBill mapRowToBill(ResultSet rs) throws SQLException {
        int id = rs.getInt("id");
        String name = rs.getString("name");
        String meterNumber = rs.getString("meter_number");
        ConsumerType type = ConsumerType.valueOf(rs.getString("consumer_type"));

        Consumer consumer = new Consumer(id, name, meterNumber, type);

        int rawUnits = rs.getInt("units_consumed");
        Integer unitsConsumed = rs.wasNull() ? null : rawUnits;

        double rawAmount = rs.getDouble("bill_amount");
        Double billAmount = rs.wasNull() ? null : rawAmount;

        String updatedAt = rs.getString("updated_at");
        String calculatedAt = rs.getString("calculated_at");

        return new ElectricityBill(consumer, unitsConsumed, billAmount, updatedAt, calculatedAt);
    }
}
