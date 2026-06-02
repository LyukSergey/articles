package com.art.examples.deadlock.fix;

public class ConsistentOrderTransfer {

    private final Object lockA = new Object();
    private final Object lockB = new Object();
    private int accountA = 1000;
    private int accountB = 1000;

    public void transferAtoB(int amount) {
        synchronized (lockA) { // always A first
            synchronized (lockB) { // then B
                accountA -= amount;
                accountB += amount;
            }
        }
    }

    public void transferBtoA(int amount) {
        synchronized (lockA) { // Same order: A first, then B
            synchronized (lockB) {
                accountB -= amount;
                accountA += amount;
            }
        }
    }

    public int getAccountA() {
        return accountA;
    }

    public int getAccountB() {
        return accountB;
    }

}
