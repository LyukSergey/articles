package com.art.examples.reentrantlock;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

public class TryLockTransfer {

    private final ReentrantLock lockA = new ReentrantLock();
    private final ReentrantLock lockB = new ReentrantLock();
    private int accountA = 1000;
    private int accountB = 1000;

    public boolean transferAtoB(int amount) throws InterruptedException {
        if (lockA.tryLock(200, TimeUnit.MILLISECONDS)) {
            try {
                Thread.sleep(50);
                if (lockB.tryLock(200, TimeUnit.MILLISECONDS)) {
                    try {
                        accountA -= amount;
                        accountB += amount;
                        return true;
                    } finally {
                        lockB.unlock();
                    }
                }
            } finally {
                lockA.unlock();
            }
        }
        return false; //in case could not acquire both locks - caller can retry
    }

    public boolean transferBtoA(int amount) throws InterruptedException {
        if (lockB.tryLock(200, TimeUnit.MILLISECONDS)) { // opposite order - now is protected from deadlock too
            try {
                Thread.sleep(50);
                if (lockA.tryLock(200, TimeUnit.MILLISECONDS)) {
                    try {
                        accountB -= amount;
                        accountA += amount;
                        return true;
                    } finally {
                        lockA.unlock();
                    }
                }
            } finally {
                lockB.unlock();
            }
        }
        return false;
    }

    public int getAccountA() {
        return accountA;
    }

    public int getAccountB() {
        return accountB;
    }
}
