package org.mms.ai;

import java.util.*;
import org.mms.flow.FlowService;
import org.mms.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import org.mms.ai.AgentProfiles.Version;

@RestController
@RequestMapping("/api/flow/studio/{tenant}/profiles")
@lombok.RequiredArgsConstructor
public class ProfileController {
    private final CurrentUser user;
    private final FlowService flow;
    private final AgentProfiles profiles;
    private final ModelGateway gateway;

    public record Profile(String role,String model,String backup,int revision,String prompt){}
    public record Publish(String prompt,Integer expectedRevision){}
    public record Rollback(Integer revision,Integer expectedRevision){}

    private long admin(long tenant){
        long actor=user.id();
        if(flow.tenants(actor).stream().noneMatch(t->String.valueOf(tenant).equals(String.valueOf(t.get("id"))) &&
            "ADMIN".equals(t.get("role"))))throw new ResponseStatusException(FORBIDDEN);
        return actor;
    }
    @GetMapping
    public List<Profile> list(@PathVariable("tenant") long tenant){
        admin(tenant);
        return AgentProfiles.ROLES.stream().map(role->{
            var v=profiles.latest(tenant,role);
            return new Profile(role,gateway.modelName(role,false),gateway.modelName(role,true),v.revision(),v.prompt());
        }).toList();
    }
    @GetMapping("/{role}")
    public List<Version> history(@PathVariable("tenant") long tenant,@PathVariable("role") String role){
        admin(tenant);
        return profiles.history(tenant,role);
    }
    @PostMapping("/{role}")
    public Version publish(@PathVariable("tenant") long tenant,@PathVariable("role") String role,@RequestBody Publish body){
        return profiles.publish(tenant,role,admin(tenant),body.expectedRevision(),body.prompt());
    }
    @PostMapping("/{role}/rollback")
    public Version rollback(@PathVariable("tenant") long tenant,@PathVariable("role") String role,@RequestBody Rollback body){
        return profiles.rollback(tenant,role,admin(tenant),body.expectedRevision(),body.revision());
    }
}
