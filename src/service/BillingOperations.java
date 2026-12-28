package service;

/**
 * Service interface defining core billing operations.
 * Demonstrates abstraction and runtime binding when implemented by BillManager.
 */
public interface BillingOperations {
    void calculateBill();
    void generateBillReport();
}
