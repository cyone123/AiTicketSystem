package com.smartticket.result;

import lombok.Data;

import java.util.List;

@Data
public class PageResult<T> {

    private Long totalCount;
    private List<T> results;

}
