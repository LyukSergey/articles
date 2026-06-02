package com.art.examples.paralelstream;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class StreamConcurrency {

    // wrong parallel stream + non-thread-safe collection = data loss or crash
    public List<Integer> unsafeParallelCollect() {
        List<Integer> result = new ArrayList<>();
        IntStream.range(0, 10000)
                .parallel()
                .forEach(result::add); // ArrayList.add() is not thread-safe
        return result;
    }

    // right: collectors create thread-local accumulators and merge safely
    public List<Integer> safeParallelCollect() {
        return IntStream.range(0, 10000)
                .parallel()
                .boxed()
                .collect(Collectors.toList());
    }

    // right: toList() — always safe, returns unmodifiable list
    public List<Integer> safeToList() {
        return IntStream.range(0, 10_000)
                .parallel()
                .boxed()
                .toList();
    }

}
