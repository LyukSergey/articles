package com.art.examples.sharedlock.fix;

public class SeparateLockRaceCondition {

    private final Object balanceLock = new Object();
    private final Object transactionLock = new Object();

    private int balance = 100;
    private int transactionCount = 0;

    public void withdraw(int amount) {
        synchronized (balanceLock) { // only locks balance operations
            sleep(300);
            balance -= amount;
            transactionCount += 1;
        }
    }

    public int getTransactionCount() {
        synchronized (transactionLock) {
            return transactionCount;
        }
    }

    public int getBalance() {
        synchronized (balanceLock) {
            return balance;
        }
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }


}
