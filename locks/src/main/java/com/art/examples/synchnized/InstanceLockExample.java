package com.art.examples.synchnized;

public class InstanceLockExample {

    private int balance = 100;

    public synchronized void withdraw(int amount) {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        balance -= amount;
    }

    public synchronized int getBalance() {
        return balance;
    }

    public String getAccountType() {
        return "SAVINGS";
    }


}
