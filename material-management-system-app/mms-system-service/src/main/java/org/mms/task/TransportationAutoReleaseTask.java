package org.mms.task;

import org.mms.repository.TransportationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class TransportationAutoReleaseTask {

    private static final Logger log = LoggerFactory.getLogger(TransportationAutoReleaseTask.class);

    @Autowired
    private TransportationRepository transportationRepository;

    @Scheduled(fixedRate = 60000)
    public void autoReleaseExpiredVehicles() {
        int rows = transportationRepository.releaseExpired(LocalDateTime.now());
        if (rows > 0) log.info("运输到期处理，更新行数 {}", rows);
    }
}
