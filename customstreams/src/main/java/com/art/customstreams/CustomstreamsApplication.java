package com.art.customstreams;

import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CustomstreamsApplication {

    public static void main(String[] args) {
        SpringApplication.run(CustomstreamsApplication.class, args);
        final List<String> strings = new java.util.ArrayList<>(List.of("b", "a", "c", "d"));
        strings.sort((o1, o2) -> o2.compareTo(o1));
        System.out.println(strings);
    }

}
