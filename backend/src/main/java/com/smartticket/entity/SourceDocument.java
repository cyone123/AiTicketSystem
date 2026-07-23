package com.smartticket.entity;


import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 
 * </p>
 *
 * @author zsh
 * @since 2025-11-26
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class SourceDocument implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Integer id;

    private String title;

    private String storageName;

    private LocalDateTime createTime;

    private Integer status;

    private Long currentIngestJobId;

    private String readyIngestVersion;

    private String ingestPhase;

    private Integer ingestProgressCurrent;

    private Integer ingestProgressTotal;

    private String ingestErrorMessage;

    private LocalDateTime updateTime;

    public SourceDocument(Integer id, String title, String storageName, LocalDateTime createTime, Integer status) {
        this.id = id;
        this.title = title;
        this.storageName = storageName;
        this.createTime = createTime;
        this.status = status;
    }
}
