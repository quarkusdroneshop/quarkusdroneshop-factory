package io.quarkusdroneshop.factory;

import io.quarkusdroneshop.factory.equipment.SimulatedDriver;
import io.quarkusdroneshop.factory.publish.Relay;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Optional;

/** 進行役の管理 API。X-Admin-Token が必要で、トークン未設定のときはすべて拒否する。 */
@Path("/sim")
@Produces(MediaType.APPLICATION_JSON)
public class SimResource {

    @Inject
    FactoryEngine engine;

    @Inject
    Relay relay;

    @ConfigProperty(name = "factory.admin-token")
    Optional<String> adminToken;

    @GET
    @Path("/state")
    public Map<String, Object> state(@HeaderParam("X-Admin-Token") String token) {
        authorize(token);
        return engine.state();
    }

    @POST
    @Path("/reset")
    public void reset(@HeaderParam("X-Admin-Token") String token) {
        authorize(token);
        engine.reset();
        relay.flush();
    }

    /** {"wrongColorNext": true} か {"stationFailureNext": "MPO"} */
    @POST
    @Path("/faults")
    @Consumes(MediaType.APPLICATION_JSON)
    public void faults(@HeaderParam("X-Admin-Token") String token, Map<String, Object> body) {
        authorize(token);
        Object station = body == null ? null : body.get("stationFailureNext");
        boolean wrongColor = body != null && Boolean.TRUE.equals(body.get("wrongColorNext"));
        if (station == null && !wrongColor) {
            throw new BadRequestException("wrongColorNext か stationFailureNext を指定してください");
        }
        if (station != null && !SimulatedDriver.STATIONS.contains(station.toString())) {
            throw new BadRequestException("ステーションは " + SimulatedDriver.STATIONS + " のいずれかです");
        }
        if (wrongColor) {
            engine.reserveFault("WRONG_COLOR", null);
        }
        if (station != null) {
            engine.reserveFault("STATION_FAILURE", station.toString());
        }
    }

    private void authorize(String token) {
        String expected = adminToken.orElse("");
        if (expected.isEmpty() || token == null || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            throw new NotAuthorizedException("X-Admin-Token");
        }
    }
}
