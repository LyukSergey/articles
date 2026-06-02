package com.art.examples.reentrantlock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class TryLockTransferTest {

    @Test
    void tryLockPreventsDeadlockEvenWithOppositeOrder() throws InterruptedException {
        //Given
        TryLockTransfer transfer = new TryLockTransfer();
        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);
        boolean[] results = new boolean[2];

        //When
        Thread t1 = new Thread(() -> {
            bothStarted.countDown();
            try {
                bothStarted.await();
                results[0] = transfer.transferAtoB(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        Thread t2 = new Thread(() -> {
            bothStarted.countDown();
            try {
                bothStarted.await();
                results[1] = transfer.transferBtoA(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });

        t1.start();
        t2.start();
        boolean finished = done.await(3, TimeUnit.SECONDS);

        //Then
        assertThat(finished)
                .as("Both threads completed — tryLock prevents deadlock")
                .isTrue();
        assertThat(transfer.getAccountA()).isEqualTo(1000);
        assertThat(transfer.getAccountB()).isEqualTo(1000);
    }

}