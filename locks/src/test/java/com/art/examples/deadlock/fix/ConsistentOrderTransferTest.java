package com.art.examples.deadlock.fix;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ConsistentOrderTransferTest {

    @Test
    void sameOrderPreventsDeadlock() throws InterruptedException {
        //Given
        ConsistentOrderTransfer transfer = new ConsistentOrderTransfer();
        CountDownLatch bothStarted = new CountDownLatch(2);
        CountDownLatch done = new CountDownLatch(2);

        //When
        Thread thread1 = new Thread(() -> {
            bothStarted.countDown();
            try {
                bothStarted.await();
            } catch (InterruptedException e) {
                return;
            }
            transfer.transferAtoB(100);
            done.countDown();
        });

        Thread thread2 = new Thread(() -> {
            bothStarted.countDown();
            try {
                bothStarted.await();
            } catch (InterruptedException e) {
                return;
            }
            transfer.transferBtoA(100);
            done.countDown();
        });

        thread1.start();
        thread2.start();

        boolean finished = done.await(3, TimeUnit.SECONDS);
        //Then
        assertThat(finished)
                .as("Both threads completed — consistent lock order prevents deadlock")
                .isTrue();
        assertThat(transfer.getAccountA()).isEqualTo(1000);
        assertThat(transfer.getAccountB()).isEqualTo(1000);
    }

}
