package com.smartticket.ai.parsing;

import com.smartticket.ai.preprocessor.IngestionProgressReporter;
import com.smartticket.entity.DocumentIngestJob;
import com.smartticket.entity.SourceDocument;
import java.nio.file.Path;

public interface DocumentParsingService {
    boolean supports(String extension);
    ParsedDocument parse(Path file, SourceDocument document, DocumentIngestJob job,
                         IngestionProgressReporter reporter);
}
