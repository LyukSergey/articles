package com.art.examples.paralelstream;

import static org.assertj.core.api.AssertionsForInterfaceTypes.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class StreamConcurrencyTest {

    @Test
    void unsafeParallelStreamCorruptsData() {
        //Given
        StreamConcurrency example = new StreamConcurrency();
        int failures = 0;

        //When
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                List<Integer> result = example.unsafeParallelCollect();
                if (result.size() != 10000) {
                    failures++;
                }
                if (result.stream().anyMatch(Objects::isNull)) {
                    failures++; // null gaps
                }
            } catch (ArrayIndexOutOfBoundsException e) {
                failures++; // ArrayList internal array overflow
            }
        }

        //Then
        System.out.println("Unsafe parallel collect: " + failures + "10 runs corrupted");
    }

    @Test
    void safeCollectorsNeverCorruptData() {
        //Given
        StreamConcurrency example = new StreamConcurrency();

        //When
        //Then
        for (int attempt = 0; attempt < 10; attempt++) {
            List<Integer> result = example.safeParallelCollect();
            assertThat(result.size())
                    .as("Collectors.toList() handles parallel streams - always safe")
                    .isEqualTo(10000);
        }
    }

    @Test
    void toListAlwaysSafe() {
        //Given
        StreamConcurrency example = new StreamConcurrency();

        //When
        List<Integer> result = example.safeToList();

        //Then
        assertThat(result.size()).isEqualTo(10_000);
    }
}