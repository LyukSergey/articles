package com.art.examples.sharedlock;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class SharedLockProblemTest {

    @Test
    void unrelatedMethodsBlockEachOther() throws InterruptedException {
        //Given
        SharedLockProblem service = new SharedLockProblem();
        long start1 = System.currentTimeMillis();
        service.getTransactionCount();
        long withoutLock = System.currentTimeMillis() - start1;
        System.out.println("getTransactionCount() without lock: " + withoutLock + "ms");

        CountDownLatch withdrawStarted = new CountDownLatch(1);
        CountDownLatch countDone = new CountDownLatch(1);
        long[] withLock = new long[1];

        //When
        new Thread(() -> {
            withdrawStarted.countDown();
            service.withdraw(10); // holds lock for 300ms
        }).start();

        withdrawStarted.await();
        Thread.sleep(50);

        long start2 = System.currentTimeMillis();
        new Thread(() -> {
            service.getTransactionCount(); // blocked by withdraw()
            withLock[0] = System.currentTimeMillis() - start2;
            countDone.countDown();
        }).start();

        countDone.await();

        //Then
        System.out.printf("getTransactionCount() with lock: %s ms%n", withLock[0]);
        System.out.printf("Difference: %s ms - this is the blocking time%n", (withLock[0] - withoutLock));

        assertThat(withLock[0])
                .as("getTransactionCount() was blocked by unrelated withdraw()")
                .isGreaterThan(withoutLock);
    }

}