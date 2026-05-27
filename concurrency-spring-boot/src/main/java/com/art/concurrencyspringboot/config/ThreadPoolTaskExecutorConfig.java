package com.art.concurrencyspringboot.config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;

@Configuration
public class ThreadPoolTaskExecutorConfig {

    public static final int QUEUE_CAPACITY = 100;
    public static final String THREAD_NAME_PREFIX = "async-";

    @Bean
    public ThreadPoolTaskExecutor taskExecutor() {
        final int corePoolSize = Runtime.getRuntime().availableProcessors();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(corePoolSize * 2);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix(THREAD_NAME_PREFIX);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    @Bean
    public ExecutorService executorService(ThreadPoolTaskExecutor taskExecutor) {
        return new DelegatingSecurityContextExecutorService(taskExecutor.getThreadPoolExecutor());
    }
}
