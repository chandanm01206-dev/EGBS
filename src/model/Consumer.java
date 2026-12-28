package model;

/**
 * Represents an electricity consumer, extending Person with meter and tariff type.
 * Demonstrates inheritance, super(), and method overriding.
 */
public class Consumer extends Person {
    private String meterNumber;
    private ConsumerType consumerType;

    /**
     * Constructs a Consumer using superclass constructor and consumer-specific fields.
     *
     * @param id           unique consumer ID
     * @param name         consumer name
     * @param meterNumber  electricity meter identifier
     * @param consumerType DOMESTIC or COMMERCIAL
     */
    public Consumer(int id, String name, String meterNumber, ConsumerType consumerType) {
        super(id, name); // Calls Person(int id, String name) constructor
        this.meterNumber = meterNumber;
        this.consumerType = consumerType;
    }

    public String getMeterNumber() {
        return meterNumber;
    }

    public ConsumerType getConsumerType() {
        return consumerType;
    }

    public void setMeterNumber(String meterNumber) {
        this.meterNumber = meterNumber;
    }

    public void setConsumerType(ConsumerType consumerType) {
        this.consumerType = consumerType;
    }

    /**
     * Overrides Person.displayDetails() to also display meter number and type.
     */
    @Override
    public void displayDetails() {
        super.displayDetails(); // Reuses base class display logic
        System.out.println("   Meter No: " + meterNumber + " | Type: " + consumerType);
    }
}
