package com.art.examples.sharedlock.fix;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import jdk.jfr.Description;
import org.junit.jupiter.api.Test;

class SeparateLockRaceConditionTest {

    @Test
    @Description("Just for demo separate locks. Race condiotions")
    void separateLocksAllowParallelExecution() throws InterruptedException {
        //Given
        SeparateLockRaceCondition service = new SeparateLockRaceCondition();
        CountDownLatch withdrawStarted = new CountDownLatch(1);
        CountDownLatch countDone = new CountDownLatch(1);
        int[] transactionCountDuringWithdraw = new int[1];
        CountDownLatch withdrawDone = new CountDownLatch(1);
        long[] countTime = new long[1];

        //When
        //Thread 1
        new Thread(() -> {
            withdrawStarted.countDown();
            service.withdraw(10); // holds balanceLock for 300ms
            withdrawDone.countDown();
        }).start();

        withdrawStarted.await();
        Thread.sleep(50);

        long start = System.currentTimeMillis();
        //Thread 2
        new Thread(() -> {
            transactionCountDuringWithdraw[0] = service.getTransactionCount(); // uses transactionLock - not blocked
            countTime[0] = System.currentTimeMillis() - start;
            countDone.countDown();
        }).start();

        countDone.await();

        //Then
        System.out.println("getTransactionCount() with separate lock: " + countTime[0] + "ms");
        assertThat(countTime[0])
                .as("getTransactionCount() was not blocked because of separate lock objects")
                .isLessThan(50);
        assertThat(service.getBalance()).isEqualTo(90);
        //Shows that locks are worked separately.
        //And race conditions can appear.
        assertThat(transactionCountDuringWithdraw[0])
                .as("transactionCount was 0 when read during withdraw — separate locks allow this")
                .isZero();
        assertThat(service.getTransactionCount()).isEqualTo(1);
    }

}