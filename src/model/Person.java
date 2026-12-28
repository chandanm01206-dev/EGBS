package model;

/**
 * Base class representing a person with basic identity attributes.
 * Demonstrates encapsulation and serves as the superclass for Consumer.
 */
public class Person {
    private int id;
    private String name;

    /**
     * Initializes a Person with an ID and name.
     *
     * @param id   unique numeric identifier
     * @param name full name of the person
     */
    public Person(int id, String name) {
        // 'this' distinguishes instance fields from constructor parameters
        this.id = id;
        this.name = name;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    /**
     * Displays basic person details. Intended to be overridden by subclasses.
     */
    public void displayDetails() {
        System.out.println("ID: " + id + " | Name: " + name);
    }
}
