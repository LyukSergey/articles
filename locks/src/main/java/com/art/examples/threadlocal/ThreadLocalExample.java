package com.art.examples.threadlocal;

import java.text.SimpleDateFormat;
import java.util.Date;

public class ThreadLocalExample {

    private static final ThreadLocal<SimpleDateFormat> DATE_FORMAT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd"));

    private static final ThreadLocal<String> REQUEST_CONTEXT = new ThreadLocal<>();

    public static String formatDate(Date date) {
        return DATE_FORMAT.get().format(date);
    }

    public static void setContext(String context) {
        REQUEST_CONTEXT.set(context);
    }

    public static String getContext() {
        return REQUEST_CONTEXT.get();
    }

    // CRITICAL: always call remove() in thread pools
    // Thread pool reuses threads — value survives across requests
    // memory leak + data leak (next request sees previous request's data)
    public static void clearContext() {
        REQUEST_CONTEXT.remove();
    }

}
