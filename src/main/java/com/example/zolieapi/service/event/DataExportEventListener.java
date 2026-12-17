package com.example.zolieapi.service.event;

import com.example.zolieapi.config.AsyncConfig;
import com.example.zolieapi.service.DataExportService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class DataExportEventListener {

    private final DataExportService dataExportService;

    @Async(AsyncConfig.EXPORT_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRequested(DataExportRequestedEvent event) {
        dataExportService.process(event.exportId());
    }
}
