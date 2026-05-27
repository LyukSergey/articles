package com.art.concurrencyspringboot.dto;

public record ProcessingResult(String sku, boolean success, String error) {

}
