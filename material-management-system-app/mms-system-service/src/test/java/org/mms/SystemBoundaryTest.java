package org.mms;

import org.junit.jupiter.api.Test;
import org.mms.exception.BusinessException;
import org.mms.pojo.entity.*;
import org.mms.pojo.request.*;
import org.mms.repository.*;
import org.mms.security.CurrentUser;
import org.mms.service.impl.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SystemBoundaryTest {
    @Test
    void historicalDeleteCannotReleaseAnotherTrip() {
        var trips = mock(TransportationRepository.class);
        var vehicles = mock(VehicleRepository.class);
        var vehicle = new Vehicle();
        vehicle.setId(1L);
        vehicle.setStatus(Vehicle.STATUS_IN_USE);
        vehicle.setCurrentTransportationId(20L);
        var trip = new Transportation();
        trip.setVehicle(vehicle);
        trip.setId(10L);
        when(trips.findLockedById(10L)).thenReturn(java.util.Optional.of(trip));
        when(vehicles.findLockedById(1L)).thenReturn(java.util.Optional.of(vehicle));
        var service = new TransportationServiceImpl();
        ReflectionTestUtils.setField(service, "actor", mock(CurrentUser.class));
        ReflectionTestUtils.setField(service, "transportationRepository", trips);
        ReflectionTestUtils.setField(service, "vehicleRepository", vehicles);
        service.delete(10L);
        assertEquals(Vehicle.STATUS_IN_USE, vehicle.getStatus());
        assertEquals(20L, vehicle.getCurrentTransportationId());
        verify(trips).delete(trip);
    }

    @Test
    void reloadFromConfiguredDirectory(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var actor = mock(CurrentUser.class);
        when(actor.has("/news-manage")).thenReturn(true);
        doCallRealMethod().when(actor).check(anyBoolean());
        var service = new FileServiceImpl(dir.toString(), actor);
        byte[] png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=");
        var file = new org.springframework.mock.web.MockMultipartFile("file", "../evil.html", "text/html", png);
        String url = service.uploadFile(file);
        assertTrue(url.startsWith("/api/file/"));
        var restarted = new FileServiceImpl(dir.toString(), actor);
        var path = restarted.resolve(url.substring("/api/file/".length()));
        assertArrayEquals(png, java.nio.file.Files.readAllBytes(path));
        assertNull(service.resolve("../evil.html"));
        assertThrows(BusinessException.class, () -> service.uploadFile(
                new org.springframework.mock.web.MockMultipartFile("file", "fake.jpg", "image/jpeg", new byte[12])));
    }

    @Test
    void forgedSubmitterDenied() {
        var actor = mock(CurrentUser.class);
        var user = new User();
        user.setId(4L);
        when(actor.user()).thenReturn(user);
        doCallRealMethod().when(actor).check(anyBoolean());
        var service = new FeedbackServiceImpl();
        ReflectionTestUtils.setField(service, "actor", actor);
        var request = new FeedbackCreateRequest();
        request.setSubmitterId(8L);
        assertThrows(ResponseStatusException.class, () -> service.create(request));
    }
}
