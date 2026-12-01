package com.smartticket.ai.parsing;

import com.smartticket.properties.MineruProperties.Provider;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/** Provider protocols end here; ingestion only sees receipts and file states. */
public interface MineruRemoteClient {
    record Upload(String url, Map<String, String> headers) { }
    record Receipt(String taskId, String fileId, Upload upload) { }
    record FileState(String status, Upload upload, String resultUrl) { }

    Provider provider();
    Receipt submit(Path file, String hash) throws IOException, InterruptedException;
    FileState poll(String taskId, String fileId) throws IOException, InterruptedException;
    void upload(Upload action, Path file) throws IOException, InterruptedException;
    void download(String url, Path target) throws IOException, InterruptedException;
}
