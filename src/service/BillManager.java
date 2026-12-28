package service;

import db.DatabaseManager;
import exception.InvalidUnitException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Scanner;
import model.Consumer;
import model.ConsumerType;
import model.ElectricityBill;
import model.Person;

/**
 * Manages registered consumers, electricity usage entries, bill calculation,
 * high-consumption filtering, multithreaded summary reporting, and SQLite persistence.
 */
public class BillManager implements BillingOperations {
    private final DatabaseManager dbManager;
    private final List<ElectricityBill> bills = new ArrayList<>();

    /**
     * Aggregated billing summary data for CLI and Web API reporting.
     */
    public static class SummaryReport {
        private final List<ElectricityBill> bills;
        private final int totalConsumers;
        private final int billedConsumers;
        private final int pendingConsumers;
        private final int highConsumptionCount;
        private final int totalUnits;
        private final double grandTotal;

        public SummaryReport(
            List<ElectricityBill> bills,
            int totalConsumers,
            int billedConsumers,
            int pendingConsumers,
            int highConsumptionCount,
            int totalUnits,
            double grandTotal
        ) {
            this.bills = bills;
            this.totalConsumers = totalConsumers;
            this.billedConsumers = billedConsumers;
            this.pendingConsumers = pendingConsumers;
            this.highConsumptionCount = highConsumptionCount;
            this.totalUnits = totalUnits;
            this.grandTotal = grandTotal;
        }

        public List<ElectricityBill> getBills() {
            return bills;
        }

        public int getTotalConsumers() {
            return totalConsumers;
        }

        public int getBilledConsumers() {
            return billedConsumers;
        }

        public int getPendingConsumers() {
            return pendingConsumers;
        }

        public int getHighConsumptionCount() {
            return highConsumptionCount;
        }

        public int getTotalUnits() {
            return totalUnits;
        }

        public double getGrandTotal() {
            return grandTotal;
        }
    }

    public BillManager() {
        this(new DatabaseManager());
    }

    public BillManager(DatabaseManager dbManager) {
        this.dbManager = dbManager;
        refreshFromDatabase();
    }

    public DatabaseManager getDatabaseManager() {
        return dbManager;
    }

    /**
     * Reloads the in-memory bill list from SQLite so CLI and web callers stay synchronized.
     */
    public synchronized void refreshFromDatabase() {
        bills.clear();
        bills.addAll(dbManager.loadAllBills());
    }

    // =========================================================================
    // Programmatic / Web Service API (Thread-Safe + SQLite-Persisted)
    // =========================================================================

    public synchronized List<ElectricityBill> getAllBills() {
        refreshFromDatabase();
        return new ArrayList<>(bills);
    }

    public synchronized List<ElectricityBill> searchBills(
        String query,
        ConsumerType typeFilter,
        boolean highConsumptionOnly
    ) {
        refreshFromDatabase();
        String normalizedQuery = (query == null) ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<ElectricityBill> results = new ArrayList<>();

        for (ElectricityBill bill : bills) {
            Consumer c = bill.getConsumer();
            if (typeFilter != null && c.getConsumerType() != typeFilter) {
                continue;
            }
            if (highConsumptionOnly) {
                Integer units = bill.getUnitsConsumed();
                if (units == null || units <= 300) {
                    continue;
                }
            }
            if (!normalizedQuery.isEmpty()) {
                String idStr = String.valueOf(c.getId());
                String name = c.getName().toLowerCase(Locale.ROOT);
                String meter = c.getMeterNumber().toLowerCase(Locale.ROOT);
                if (!idStr.contains(normalizedQuery)
                    && !name.contains(normalizedQuery)
                    && !meter.contains(normalizedQuery)) {
                    continue;
                }
            }
            results.add(bill);
        }
        return results;
    }

    public synchronized ElectricityBill getBillByConsumerId(int id) {
        return dbManager.findBillByConsumerId(id);
    }

    public synchronized ElectricityBill createConsumer(
        Integer requestedId,
        String name,
        String meterNumber,
        ConsumerType type
    ) {
        String cleanName = requireNonEmpty(name, "Consumer name");
        String cleanMeter = requireNonEmpty(meterNumber, "Meter number");
        if (type == null) {
            throw new IllegalArgumentException("Consumer type must be DOMESTIC or COMMERCIAL.");
        }

        int id = (requestedId != null) ? requestedId : dbManager.getNextConsumerId();
        if (id <= 0) {
            throw new IllegalArgumentException("Consumer ID must be a positive integer greater than 0.");
        }
        if (dbManager.findBillByConsumerId(id) != null) {
            throw new IllegalStateException(
                "Consumer with ID " + id + " already exists. Duplicate IDs are not allowed."
            );
        }

        Consumer consumer = new Consumer(id, cleanName, cleanMeter, type);
        dbManager.insertConsumer(consumer);
        refreshFromDatabase();
        return dbManager.findBillByConsumerId(id);
    }

    public synchronized ElectricityBill updateConsumer(
        int id,
        String name,
        String meterNumber,
        ConsumerType type
    ) {
        ElectricityBill existing = dbManager.findBillByConsumerId(id);
        if (existing == null) {
            throw new NoSuchElementException("Consumer with ID " + id + " not found.");
        }

        String cleanName = requireNonEmpty(name, "Consumer name");
        String cleanMeter = requireNonEmpty(meterNumber, "Meter number");
        if (type == null) {
            throw new IllegalArgumentException("Consumer type must be DOMESTIC or COMMERCIAL.");
        }

        Consumer consumer = existing.getConsumer();
        boolean typeChanged = consumer.getConsumerType() != type;
        consumer.setName(cleanName);
        consumer.setMeterNumber(cleanMeter);
        consumer.setConsumerType(type);

        dbManager.updateConsumer(consumer, typeChanged);
        refreshFromDatabase();
        return dbManager.findBillByConsumerId(id);
    }

    public synchronized boolean deleteConsumer(int id) {
        boolean deleted = dbManager.deleteConsumer(id);
        if (!deleted) {
            throw new NoSuchElementException("Consumer with ID " + id + " not found.");
        }
        refreshFromDatabase();
        return true;
    }

    public synchronized ElectricityBill recordUsage(int id, int units) throws InvalidUnitException {
        ElectricityBill bill = dbManager.findBillByConsumerId(id);
        if (bill == null) {
            throw new NoSuchElementException("Consumer with ID " + id + " not found.");
        }

        bill.setUsage(units);
        dbManager.saveUsage(id, units);
        refreshFromDatabase();
        return dbManager.findBillByConsumerId(id);
    }

    public synchronized ElectricityBill calculateIndividualBill(int id) {
        ElectricityBill bill = dbManager.findBillByConsumerId(id);
        if (bill == null) {
            throw new NoSuchElementException("Consumer with ID " + id + " not found.");
        }
        if (bill.getUnitsConsumed() == null) {
            throw new IllegalStateException(
                "Usage not entered yet for " + bill.getConsumer().getName() + " (ID " + id + ")."
            );
        }

        bill.calculateBill();
        dbManager.saveCalculatedBill(bill);
        refreshFromDatabase();
        return dbManager.findBillByConsumerId(id);
    }

    public synchronized List<ElectricityBill> getHighConsumptionBills() {
        return searchBills(null, null, true);
    }

    public synchronized SummaryReport generateSummaryReportData(boolean recalculateAll) {
        refreshFromDatabase();

        if (recalculateAll) {
            for (ElectricityBill bill : bills) {
                if (bill.getUnitsConsumed() != null) {
                    bill.calculateBill();
                    dbManager.saveCalculatedBill(bill);
                }
            }
            refreshFromDatabase();
        }

        double grandTotal = 0.0;
        int totalUnits = 0;
        int billedCount = 0;
        int pendingCount = 0;
        int highConsumptionCount = 0;

        for (ElectricityBill bill : bills) {
            Integer unitsObj = bill.getUnitsConsumed();
            Double amountObj = bill.getBillAmount();

            if (unitsObj != null && unitsObj > 300) {
                highConsumptionCount++;
            }
            if (unitsObj != null && amountObj != null) {
                totalUnits += unitsObj;
                grandTotal += amountObj;
                billedCount++;
            } else {
                pendingCount++;
            }
        }

        return new SummaryReport(
            new ArrayList<>(bills),
            bills.size(),
            billedCount,
            pendingCount,
            highConsumptionCount,
            totalUnits,
            grandTotal
        );
    }

    /**
     * Inserts sample consumers for quick evaluation if their IDs are not already present.
     *
     * @return number of sample records created
     */
    public synchronized int seedSampleConsumers() {
        Object[][] samples = new Object[][] {
            {101, "Aarav Sharma", "MTR-1001", ConsumerType.DOMESTIC, 85, true},
            {102, "Priya Nair", "MTR-1002", ConsumerType.DOMESTIC, 240, true},
            {103, "Vikram Mehta", "MTR-1003", ConsumerType.DOMESTIC, 420, true},
            {104, "Apex Tech Solutions", "MTR-2001", ConsumerType.COMMERCIAL, 560, true},
            {105, "GreenLeaf Cafe", "MTR-2002", ConsumerType.COMMERCIAL, null, false}
        };

        int inserted = 0;
        for (Object[] row : samples) {
            int id = (Integer) row[0];
            if (dbManager.findBillByConsumerId(id) != null) {
                continue;
            }
            Consumer consumer = new Consumer(
                id,
                (String) row[1],
                (String) row[2],
                (ConsumerType) row[3]
            );
            dbManager.insertConsumer(consumer);
            Integer units = (Integer) row[4];
            boolean shouldCalculate = (Boolean) row[5];
            if (units != null) {
                dbManager.saveUsage(id, units);
                if (shouldCalculate) {
                    ElectricityBill bill = dbManager.findBillByConsumerId(id);
                    if (bill != null) {
                        bill.calculateBill();
                        dbManager.saveCalculatedBill(bill);
                    }
                }
            }
            inserted++;
        }
        refreshFromDatabase();
        return inserted;
    }

    // =========================================================================
    // Console CLI Operations (Preserved + Persisted in SQLite)
    // =========================================================================

    /**
     * Registers a new consumer after checking for valid numeric/non-duplicate IDs.
     *
     * @param scanner shared console input scanner
     */
    public void addConsumer(Scanner scanner) {
        refreshFromDatabase();
        int id = readPositiveInt(scanner, "Enter Consumer ID: ");

        if (findBillByConsumerId(id) != null) {
            System.out.println("Error: Consumer with ID " + id + " already exists. Duplicate IDs are not allowed.");
            return;
        }

        String name = readNonEmptyString(scanner, "Enter Consumer Name: ");
        String meterNumber = readNonEmptyString(scanner, "Enter Meter Number: ");
        ConsumerType type = readConsumerType(scanner);

        createConsumer(id, name, meterNumber, type);
        System.out.println("Consumer '" + name + "' (ID " + id + ", " + type + ") added and saved to database.");
    }

    /**
     * Displays all registered consumers using a Person reference to demonstrate
     * overridden method invocation (runtime polymorphism).
     */
    public void displayAllConsumers() {
        refreshFromDatabase();
        if (bills.isEmpty()) {
            System.out.println("No consumers registered yet.");
            return;
        }

        System.out.println("\n---------------- REGISTERED CONSUMERS ----------------");
        for (ElectricityBill bill : bills) {
            // Upcasting: Person reference points to a Consumer object
            Person personRef = bill.getConsumer();
            // Runtime polymorphism: invokes Consumer's overridden displayDetails()
            personRef.displayDetails();

            Integer units = bill.getUnitsConsumed();
            String usageStatus = (units == null) ? "Not entered" : (units + " units");
            System.out.println("   Usage Status: " + usageStatus);
            System.out.println("------------------------------------------------------");
        }
    }

    /**
     * Prompts for a consumer ID and records electricity units for that consumer.
     *
     * @param scanner shared console input scanner
     */
    public void enterConsumerUsage(Scanner scanner) {
        refreshFromDatabase();
        if (bills.isEmpty()) {
            System.out.println("No consumers registered yet. Please add a consumer first (Option 1).");
            return;
        }

        int id = readPositiveInt(scanner, "Enter Consumer ID to enter usage: ");
        ElectricityBill bill = findBillByConsumerId(id);

        if (bill == null) {
            System.out.println("Consumer with ID " + id + " not found.");
            return;
        }

        bill.inputUsage();
        if (bill.getUnitsConsumed() != null) {
            dbManager.saveUsage(id, bill.getUnitsConsumed());
            refreshFromDatabase();
        }
    }

    /**
     * Calculates and displays the individual bill for a specific consumer using
     * billCalculationThread.
     *
     * @param scanner shared console input scanner
     */
    public void calculateAndDisplayIndividualBill(Scanner scanner) {
        refreshFromDatabase();
        if (bills.isEmpty()) {
            System.out.println("No consumers registered yet. Please add a consumer first (Option 1).");
            return;
        }

        int id = readPositiveInt(scanner, "Enter Consumer ID to calculate bill: ");
        ElectricityBill bill = findBillByConsumerId(id);

        if (bill == null) {
            System.out.println("Consumer with ID " + id + " not found.");
            return;
        }

        if (bill.getUnitsConsumed() == null) {
            System.out.println("Usage not entered yet for " + bill.getConsumer().getName()
                + " (ID " + id + "). Please enter usage first (Option 3).");
            return;
        }

        Thread billCalculationThread = new Thread(() -> {
            System.out.println("[" + Thread.currentThread().getName()
                + "] Calculating bill for Consumer ID " + id + "...");
            sleepQuietly(300);
            bill.calculateBill();
            dbManager.saveCalculatedBill(bill);
            System.out.println("[" + Thread.currentThread().getName()
                + "] Finished calculating bill for Consumer ID " + id + ".");
        }, "billCalculationThread");

        billCalculationThread.start();
        joinThread(billCalculationThread);
        refreshFromDatabase();

        ElectricityBill refreshed = findBillByConsumerId(id);
        (refreshed != null ? refreshed : bill).displayBill();
    }

    /**
     * Displays all consumers whose consumption is strictly above 300 units.
     */
    public void displayHighConsumptionConsumers() {
        refreshFromDatabase();
        if (bills.isEmpty()) {
            System.out.println("No consumers registered yet.");
            return;
        }

        System.out.println("\n------- HIGH CONSUMPTION CONSUMERS (> 300 UNITS) -------");
        boolean found = false;

        for (ElectricityBill bill : bills) {
            Integer unitsObj = bill.getUnitsConsumed();
            if (unitsObj == null) {
                continue; // Skip consumers whose usage has not been entered
            }

            // UNBOXING: Integer wrapper -> primitive int for comparison
            int units = unitsObj;
            if (units > 300) {
                found = true;
                Consumer c = bill.getConsumer();
                String billText = (bill.getBillAmount() != null)
                    ? String.format("Rs %.2f", bill.getBillAmount())
                    : "Not calculated yet";
                System.out.println("ID: " + c.getId()
                    + " | Name: " + c.getName()
                    + " | Type: " + c.getConsumerType()
                    + " | Units: " + units
                    + " | Bill: " + billText);
            }
        }

        if (!found) {
            System.out.println("No consumers found with consumption above 300 units.");
        }
        System.out.println("--------------------------------------------------------");
    }

    /**
     * Calculates bills for all consumers that have usage recorded and persists them.
     */
    @Override
    public void calculateBill() {
        String threadName = Thread.currentThread().getName();

        for (ElectricityBill bill : bills) {
            Consumer c = bill.getConsumer();
            sleepQuietly(250);

            if (bill.getUnitsConsumed() == null) {
                System.out.println("[" + threadName + "] Skipping ID " + c.getId()
                    + " (" + c.getName() + ") - usage not entered.");
            } else {
                double amount = bill.calculateBill();
                dbManager.saveCalculatedBill(bill);
                System.out.printf("[%s] Calculated bill for ID %d (%s): Rs %.2f%n",
                    threadName, c.getId(), c.getName(), amount);
            }
        }
    }

    /**
     * Coordinates billCalculationThread and billReportThread using join() so that
     * the summary report begins only after all bill calculations finish.
     */
    @Override
    public void generateBillReport() {
        refreshFromDatabase();
        if (bills.isEmpty()) {
            System.out.println("No consumers registered yet. Cannot generate billing report.");
            return;
        }

        boolean anyUsageEntered = false;
        for (ElectricityBill bill : bills) {
            if (bill.getUnitsConsumed() != null) {
                anyUsageEntered = true;
                break;
            }
        }

        if (!anyUsageEntered) {
            System.out.println("Usage not entered for any consumer yet. Please enter usage first (Option 3).");
            return;
        }

        Thread billCalculationThread = new Thread(() -> {
            System.out.println("\n[" + Thread.currentThread().getName() + "] Starting batch bill calculation...");
            calculateBill();
            System.out.println("[" + Thread.currentThread().getName() + "] All bill calculations completed.");
        }, "billCalculationThread");

        Thread billReportThread = new Thread(() -> {
            System.out.println("\n[" + Thread.currentThread().getName() + "] Starting summary report generation...");
            sleepQuietly(300);
            printSummaryReport();
            System.out.println("[" + Thread.currentThread().getName() + "] Summary report completed.");
        }, "billReportThread");

        billCalculationThread.start();
        // join() guarantees billReportThread starts ONLY after billCalculationThread finishes
        joinThread(billCalculationThread);

        billReportThread.start();
        // join() guarantees menu returns only after report printing finishes
        joinThread(billReportThread);
    }

    private void printSummaryReport() {
        SummaryReport report = generateSummaryReportData(false);
        System.out.println("\n==================== SUMMARY BILLING REPORT ====================");
        System.out.printf("%-5s %-16s %-10s %-11s %-8s %-12s%n",
            "ID", "Name", "Meter No", "Type", "Units", "Bill (Rs)");
        System.out.println("----------------------------------------------------------------");

        for (ElectricityBill bill : report.getBills()) {
            Consumer c = bill.getConsumer();
            Integer unitsObj = bill.getUnitsConsumed();
            Double amountObj = bill.getBillAmount();

            if (unitsObj != null && amountObj != null) {
                int units = unitsObj;
                double amount = amountObj;
                System.out.printf("%-5d %-16s %-10s %-11s %-8d Rs %-9.2f%n",
                    c.getId(), c.getName(), c.getMeterNumber(), c.getConsumerType(), units, amount);
            } else {
                System.out.printf("%-5d %-16s %-10s %-11s %-8s %-12s%n",
                    c.getId(), c.getName(), c.getMeterNumber(), c.getConsumerType(), "N/A", "No Usage");
            }
        }

        System.out.println("----------------------------------------------------------------");
        System.out.println("Total Consumers      : " + report.getTotalConsumers());
        System.out.println("Billed Consumers     : " + report.getBilledConsumers());
        System.out.println("Pending (No Usage)   : " + report.getPendingConsumers());
        System.out.println("Total Units Consumed : " + report.getTotalUnits() + " units");
        System.out.printf("Total Billing Amount : Rs %.2f%n", report.getGrandTotal());
        System.out.println("================================================================");
    }

    private ElectricityBill findBillByConsumerId(int id) {
        for (ElectricityBill bill : bills) {
            if (bill.getConsumer().getId() == id) {
                return bill;
            }
        }
        return null;
    }

    private String requireNonEmpty(String value, String fieldLabel) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldLabel + " cannot be empty.");
        }
        return value.trim();
    }

    private int readPositiveInt(Scanner scanner, String prompt) {
        while (true) {
            System.out.print(prompt);
            String input = scanner.nextLine().trim();
            try {
                int value = Integer.parseInt(input);
                if (value <= 0) {
                    System.out.println("Error: Please enter a positive integer greater than 0.");
                } else {
                    return value;
                }
            } catch (NumberFormatException e) {
                System.out.println("Error: Non-numeric input '" + input + "'. Please enter a valid integer.");
            }
        }
    }

    private String readNonEmptyString(Scanner scanner, String prompt) {
        while (true) {
            System.out.print(prompt);
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) {
                System.out.println("Error: Input cannot be empty. Please try again.");
            } else {
                return input;
            }
        }
    }

    private ConsumerType readConsumerType(Scanner scanner) {
        while (true) {
            System.out.println("Select Consumer Type: 1. DOMESTIC  2. COMMERCIAL");
            System.out.print("Enter type choice (1 or 2): ");
            String input = scanner.nextLine().trim();
            switch (input) {
                case "1":
                    return ConsumerType.DOMESTIC;
                case "2":
                    return ConsumerType.COMMERCIAL;
                default:
                    System.out.println("Error: Invalid selection '" + input + "'. Enter 1 or 2.");
            }
        }
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.out.println("Thread sleep interrupted: " + e.getMessage());
        }
    }

    private void joinThread(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.out.println("Thread join interrupted: " + e.getMessage());
        }
    }
}
