package com.art.examples.sharedlock;

/**
 * Unrelated operations block each other.
 */
public class SharedLockProblem {

    private int balance = 100;
    private int transactionCount = 0;

    public synchronized void withdraw(int amount) {
        sleep(300);
        balance -= amount;
    }

    public synchronized int getTransactionCount() {
        return transactionCount;
    }

    public synchronized int getBalance() {
        return balance;
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
