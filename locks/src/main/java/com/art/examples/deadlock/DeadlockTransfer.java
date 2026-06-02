package com.art.examples.deadlock;

public class DeadlockTransfer {

    private final Object lockA = new Object();
    private final Object lockB = new Object();
    private int accountA = 1000;
    private int accountB = 1000;

    /**
     * Transfer money from account A to B.
     *
     * @param amount
     */
    public void transferAtoB(int amount) {
        synchronized (lockA) {
            sleep(50); // simulate validation, gives Thread_2 time to lock B
            synchronized (lockB) {
                accountA -= amount;
                accountB += amount;
            }
        }
    }

    /**
     * Transfer money from account B to A.
     *
     * @param amount
     */
    public void transferBtoA(int amount) {
        synchronized (lockB) { // Opposite order - this causes the deadlock
            sleep(50);
            synchronized (lockA) {
                accountB -= amount;
                accountA += amount;
            }
        }
    }

    public int getAccountA() { return accountA; }
    public int getAccountB() { return accountB; }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

}
