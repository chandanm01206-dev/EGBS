package model;

import exception.InvalidUnitException;
import java.util.Scanner;

/**
 * Represents an electricity bill for a single consumer.
 * Uses wrapper types (Integer, Double) to support null ("not entered") state
 * and demonstrate autoboxing/unboxing, slab calculation, and custom exception validation.
 */
public class ElectricityBill {
    // Shared Scanner reference so all console reads share System.in cleanly
    private static Scanner sharedScanner;

    private final Consumer consumer;
    private Integer unitsConsumed; // Wrapper class: null means usage not entered yet
    private Double billAmount;     // Wrapper class: null means bill not calculated yet
    private String updatedAt;
    private String calculatedAt;

    /**
     * Creates an ElectricityBill record for the given consumer.
     *
     * @param consumer the registered consumer
     */
    public ElectricityBill(Consumer consumer) {
        this(consumer, null, null, null, null);
    }

    /**
     * Reconstructs an ElectricityBill record from persisted database fields.
     *
     * @param consumer     the registered consumer
     * @param unitsConsumed persisted usage units, or null
     * @param billAmount    persisted total bill amount, or null
     * @param updatedAt     last update timestamp string, or null
     * @param calculatedAt  last calculation timestamp string, or null
     */
    public ElectricityBill(
        Consumer consumer,
        Integer unitsConsumed,
        Double billAmount,
        String updatedAt,
        String calculatedAt
    ) {
        this.consumer = consumer;
        this.unitsConsumed = unitsConsumed;
        this.billAmount = billAmount;
        this.updatedAt = updatedAt;
        this.calculatedAt = calculatedAt;
    }

    /**
     * Sets the shared Scanner instance used by inputUsage().
     *
     * @param scanner Scanner reading from System.in
     */
    public static void setScanner(Scanner scanner) {
        sharedScanner = scanner;
    }

    private static Scanner getScanner() {
        if (sharedScanner == null) {
            sharedScanner = new Scanner(System.in);
        }
        return sharedScanner;
    }

    public Consumer getConsumer() {
        return consumer;
    }

    public Integer getUnitsConsumed() {
        return unitsConsumed;
    }

    public Double getBillAmount() {
        return billAmount;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getCalculatedAt() {
        return calculatedAt;
    }

    public void setCalculatedAt(String calculatedAt) {
        this.calculatedAt = calculatedAt;
    }

    /**
     * Validates that the entered electricity units are non-negative.
     *
     * @param units number of units consumed
     * @throws InvalidUnitException if units is negative
     */
    public void validateUnits(int units) throws InvalidUnitException {
        if (units < 0) {
            throw new InvalidUnitException(
                "Invalid units (" + units + "): Units consumed cannot be negative."
            );
        }
    }

    /**
     * Validates and sets electricity usage for this consumer, clearing any stale bill amount.
     *
     * @param units number of units consumed
     * @throws InvalidUnitException if units is negative
     */
    public void setUsage(int units) throws InvalidUnitException {
        validateUnits(units);
        // AUTOBOXING: primitive int (units) is automatically converted to Integer object
        this.unitsConsumed = units;
        this.billAmount = null; // Reset previous bill whenever usage changes
        this.calculatedAt = null;
    }

    /**
     * Prompts the user to enter electricity usage for this consumer.
     * Handles non-numeric input and catches InvalidUnitException for negative units.
     */
    public void inputUsage() {
        Scanner sc = getScanner();

        while (true) {
            System.out.print("Enter units consumed for " + consumer.getName()
                + " (ID " + consumer.getId() + "): ");
            String input = sc.nextLine().trim();

            try {
                int parsedUnits = Integer.parseInt(input);
                setUsage(parsedUnits);
                System.out.println("Usage recorded: " + this.unitsConsumed + " units.");
                break;
            } catch (NumberFormatException e) {
                System.out.println("Error: Non-numeric input '" + input + "'. Please enter a whole number.");
            } catch (InvalidUnitException e) {
                System.out.println("InvalidUnitException caught: " + e.getMessage());
            }
        }
    }

    /**
     * Calculates the slab-wise electricity bill plus fixed charge based on ConsumerType.
     *
     * @return total bill amount in Rupees
     */
    public double calculateBill() {
        if (unitsConsumed == null) {
            System.out.println("Usage not entered for Consumer ID " + consumer.getId() + ".");
            return 0.0;
        }

        // UNBOXING: Integer wrapper (unitsConsumed) is automatically converted to primitive int
        int units = this.unitsConsumed;
        double fixedCharge = getFixedCharge();
        double energyCharge = computeEnergyCharge(units);
        double total = energyCharge + fixedCharge;

        // AUTOBOXING: primitive double (total) is automatically converted to Double object
        this.billAmount = total;

        // UNBOXING: Double wrapper (this.billAmount) is automatically converted to primitive double on return
        return this.billAmount;
    }

    /**
     * Returns the fixed monthly charge for this consumer's tariff category.
     *
     * @return fixed charge in Rupees
     */
    public double getFixedCharge() {
        return (consumer.getConsumerType() == ConsumerType.DOMESTIC) ? 50.0 : 150.0;
    }

    /**
     * Computes the energy charge from current units without modifying stored bill state.
     *
     * @return energy charge in Rupees, or 0.0 if usage is not entered
     */
    public double getEnergyCharge() {
        if (unitsConsumed == null) {
            return 0.0;
        }
        if (billAmount != null) {
            return billAmount - getFixedCharge();
        }
        return computeEnergyCharge(unitsConsumed);
    }

    private double computeEnergyCharge(int units) {
        double[] rates = getSlabRates();
        if (units <= 100) {
            return units * rates[0];
        } else if (units <= 300) {
            return (100 * rates[0]) + ((units - 100) * rates[1]);
        } else {
            return (100 * rates[0]) + (200 * rates[1]) + ((units - 300) * rates[2]);
        }
    }

    /**
     * Returns the three slab rates [0-100, 101-300, >300] for the consumer's category.
     *
     * @return array of 3 slab rates in Rs/unit
     */
    public double[] getSlabRates() {
        switch (consumer.getConsumerType()) {
            case DOMESTIC:
                return new double[] {3.0, 5.0, 7.0};
            case COMMERCIAL:
                return new double[] {6.0, 8.0, 10.0};
            default:
                throw new IllegalStateException("Unsupported consumer type: " + consumer.getConsumerType());
        }
    }

    /**
     * Displays the detailed electricity bill for this consumer.
     */
    public void displayBill() {
        System.out.println("\n================ ELECTRICITY BILL ================");
        System.out.println("Consumer ID   : " + consumer.getId());
        System.out.println("Consumer Name : " + consumer.getName());
        System.out.println("Meter Number  : " + consumer.getMeterNumber());
        System.out.println("Consumer Type : " + consumer.getConsumerType());

        if (unitsConsumed == null) {
            System.out.println("Status        : Usage not entered yet.");
            System.out.println("==================================================");
            return;
        }

        if (billAmount == null) {
            System.out.println("Units Consumed: " + unitsConsumed);
            System.out.println("Status        : Bill not calculated yet.");
            System.out.println("==================================================");
            return;
        }

        // UNBOXING: Integer -> int and Double -> double for formatting and display
        int units = unitsConsumed;
        double amount = billAmount;
        double fixedCharge = getFixedCharge();
        double energyCharge = amount - fixedCharge;

        System.out.println("Units Consumed: " + units + " units");
        System.out.printf("Energy Charge : Rs %.2f%n", energyCharge);
        System.out.printf("Fixed Charge  : Rs %.2f%n", fixedCharge);
        System.out.println("--------------------------------------------------");
        System.out.printf("Total Bill    : Rs %.2f%n", amount);
        System.out.println("==================================================");
    }
}
