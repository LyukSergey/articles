package com.art.examples.deadlock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class DeadlockTransferTest {

    @Test
    void oppositeOrderCausesDeadlock() throws InterruptedException {
        //Given
        DeadlockTransfer transfer = new DeadlockTransfer();
        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);

        //When
        //We use CountDownLatch bothStarted to ensure that both threads
        // are started before we start the transfer
        Thread thread1 = new Thread(() -> {
            bothStarted.countDown();
            try { bothStarted.await(); } catch (InterruptedException e) { return; }
            transfer.transferAtoB(100);
            done.countDown();
        });
        Thread thread2 = new Thread(() -> {
            bothStarted.countDown();
            try { bothStarted.await(); } catch (InterruptedException e) { return; }
            transfer.transferBtoA(100);
            done.countDown();
        });

        thread1.start();
        thread2.start();
        boolean finished = done.await(3, TimeUnit.SECONDS);
        if (!finished) {
            thread1.interrupt();
            thread2.interrupt();
        }

        //Then
        assertThat(finished)
                .as("Threads deadlocked — neither completed within 3 seconds")
                .isFalse();
    }
}