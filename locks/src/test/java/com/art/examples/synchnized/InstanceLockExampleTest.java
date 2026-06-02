package com.art.examples.synchnized;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class InstanceLockExampleTest {

    @Test
    void synchronizedBlocksOtherMethods() throws InterruptedException {
        //Given
        InstanceLockExample account = new InstanceLockExample();

        //When
        //Call without lock
        long start1 = System.currentTimeMillis();
        account.getBalance();
        long withoutLock = System.currentTimeMillis() - start1;
        System.out.println("getBalance() without lock: " + withoutLock + "ms");

        //Call with lock
        CountDownLatch withdrawStarted = new CountDownLatch(1);
        CountDownLatch balanceDone = new CountDownLatch(1);
        long[] withLock = new long[1];

        new Thread(() -> {
            withdrawStarted.countDown();
            account.withdraw(10); // тримає лок 300ms
        }).start();

        withdrawStarted.await();
        Thread.sleep(50);

        long start2 = System.currentTimeMillis();
        new Thread(() -> {
            account.getBalance(); // already blocked by Thread 1
            withLock[0] = System.currentTimeMillis() - start2;
            balanceDone.countDown();
        }).start();

        balanceDone.await();
        System.out.println("getBalance() with lock:  " + withLock[0] + "ms");

        //Then
        System.out.println("Difference: " + (withLock[0] - withoutLock) + "ms - blocking time");
        assertThat(withLock[0] > withoutLock).isTrue();
    }

}