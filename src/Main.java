import java.util.Scanner;
import model.ElectricityBill;
import service.BillManager;
import service.BillingOperations;
import web.WebServer;

/**
 * Entry point for the Electricity Bill Generation System (EBGS).
 * Supports both the interactive console CLI and launching the web server via --web.
 */
public class Main {
    private static final Scanner scanner = new Scanner(System.in);

    // Runtime binding: interface reference BillingOperations holds a BillManager object
    private static final BillingOperations bo = new BillManager();
    // Same instance referenced as BillManager for consumer registration and menu helpers
    private static final BillManager billManager = (BillManager) bo;

    public static void main(String[] args) {
        for (String arg : args) {
            if ("--web".equalsIgnoreCase(arg)) {
                WebServer.main(args);
                return;
            }
        }

        ElectricityBill.setScanner(scanner);

        int choice;
        System.out.println("===================================================");
        System.out.println("   ELECTRICITY BILL GENERATION SYSTEM (EBGS)");
        System.out.println("===================================================");
        System.out.println("Database: " + billManager.getDatabaseManager().getDbPath());

        // do-while loop repeats menu until the user selects Exit (7)
        do {
            showMenu();
            System.out.print("Enter your choice (1-7): ");
            String input = scanner.nextLine().trim();

            if (input.isEmpty()) {
                System.out.println("Empty input! Please enter a number between 1 and 7.");
                choice = 0;
                continue;
            }

            try {
                choice = Integer.parseInt(input);
                handleMenuChoice(choice);
            } catch (NumberFormatException e) {
                System.out.println("Error: Non-numeric input '" + input + "'. Please enter a number (1-7).");
                choice = 0; // Continue loop safely without crashing
            }
        } while (choice != 7);

        scanner.close();
    }

    /**
     * Displays the interactive console menu options.
     */
    public static void showMenu() {
        System.out.println("\n-------------------- MAIN MENU --------------------");
        System.out.println("1. Add consumer");
        System.out.println("2. Display consumers");
        System.out.println("3. Enter usage");
        System.out.println("4. Calculate and show individual bill");
        System.out.println("5. High-consumption list (above 300 units)");
        System.out.println("6. Summary report of total billing");
        System.out.println("7. Exit");
        System.out.println("---------------------------------------------------");
    }

    /**
     * Dispatches user menu choice to the corresponding billing operation.
     *
     * @param choice validated menu option from 1 to 7
     */
    public static void handleMenuChoice(int choice) {
        switch (choice) {
            case 1:
                billManager.addConsumer(scanner);
                break;
            case 2:
                billManager.displayAllConsumers();
                break;
            case 3:
                billManager.enterConsumerUsage(scanner);
                break;
            case 4:
                billManager.calculateAndDisplayIndividualBill(scanner);
                break;
            case 5:
                billManager.displayHighConsumptionConsumers();
                break;
            case 6:
                // Dynamic method dispatch (runtime binding):
                // Compiler checks BillingOperations.generateBillReport(),
                // JVM invokes BillManager.generateBillReport() at runtime.
                bo.generateBillReport();
                break;
            case 7:
                System.out.println("Thank you for using Electricity Bill Generation System (EBGS). Goodbye!");
                break;
            default:
                System.out.println("Invalid choice! Please select an option from 1 to 7.");
        }
    }
}
