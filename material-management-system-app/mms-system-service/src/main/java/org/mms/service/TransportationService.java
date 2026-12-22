package org.mms.service;

import org.mms.pojo.entity.Transportation;
import org.mms.pojo.request.TransportationRequest;

import java.util.List;

public interface TransportationService {
    List<Transportation> list();
    Transportation getById(Long id);
    Transportation create(TransportationRequest request);
    Transportation update(TransportationRequest request);
    void delete(Long id);
}