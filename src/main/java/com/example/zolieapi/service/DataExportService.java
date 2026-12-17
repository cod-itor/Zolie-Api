package com.example.zolieapi.service;

import com.example.zolieapi.dto.response.DataExportResponse;
import java.util.UUID;

public interface DataExportService {

    DataExportResponse request(UUID userId);

    DataExportResponse latest(UUID userId);

    void process(UUID exportId);

    void processQueued();
}
