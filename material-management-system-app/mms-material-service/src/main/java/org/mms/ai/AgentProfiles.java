package org.mms.ai;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@lombok.RequiredArgsConstructor
public class AgentProfiles {
    static final List<String> ROLES=List.of("planner","reviewer","procurement","inventory","inbound","consumption","policy","risk","review");
    private final JdbcTemplate db;
    public record Version(int revision,String prompt,long actor,long createdMs){}
    private static final Version DEFAULT=new Version(0,"",0,0);

    private List<Version> versions(long tenant,String role,String suffix){
        if(!ROLES.contains(role))throw new ResponseStatusException(BAD_REQUEST);
        return db.query("SELECT revision,prompt,actor,created_ms FROM fm_agent_profile WHERE tenant_id=? AND agent_role=? ORDER BY revision DESC"+suffix,
            (rs,i)->new Version(rs.getInt(1),rs.getString(2),rs.getLong(3),rs.getLong(4)),tenant,role);
    }
    Version latest(long tenant,String role){
        return versions(tenant,role," LIMIT 1").stream().findFirst().orElse(DEFAULT);
    }
    List<Version> history(long tenant,String role){
        return versions(tenant,role,"");
    }
    Version rollback(long tenant,String role,long actor,Integer expected,Integer revision){
        if(revision==null)throw new ResponseStatusException(BAD_REQUEST);
        var source=revision==0?DEFAULT:history(tenant,role).stream().filter(v->v.revision()==revision)
            .findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        return publish(tenant,role,actor,expected,source.prompt());
    }
    Version publish(long tenant,String role,long actor,Integer expected,String prompt){
        if(expected==null || expected<0 || prompt==null || prompt.length()>800 ||
            prompt.matches("(?is).*(bearer\\s+|eyJ[\\w-]+\\.|sk-[\\w-]{10,}).*"))
            throw new ResponseStatusException(BAD_REQUEST);
        if(latest(tenant,role).revision()!=expected)throw new ResponseStatusException(CONFLICT);
        var next=new Version(expected+1,prompt.strip(),actor,System.currentTimeMillis());
        try{
            db.update("INSERT INTO fm_agent_profile(tenant_id,agent_role,revision,prompt,actor,created_ms) VALUES(?,?,?,?,?,?)",
                tenant,role,next.revision(),next.prompt(),actor,next.createdMs());
        }catch(DuplicateKeyException race){throw new ResponseStatusException(CONFLICT);}
        return next;
    }
}
