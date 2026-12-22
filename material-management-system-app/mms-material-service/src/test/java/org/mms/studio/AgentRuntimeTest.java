package org.mms.studio;

import org.junit.jupiter.api.Test;
import org.mms.agent.AgentRuntime;
import org.mms.agent.AgentRuntime.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AgentRuntimeTest {
    private final Set<String> read=Set.of("read");
    private final Plugin<String> source=()->List.of(
        new Ability<>("source",List.of(),read,(step,data)->"value"));
    private final Plugin<String> consumer=()->List.of(
        new Ability<>("copy",List.of("source"),Set.of(),(step,data)->data.get(step.after().getFirst())),
        new Ability<>("end",List.of(),Set.of(),(step,data)->"ok"));
    private final AgentRuntime<String> runtime=new AgentRuntime<>(List.of(consumer,source));
    private final List<String> targets=List.of("copy","source");

    @Test void crossPluginReuse(){
        var plan=runtime.compile(targets,read,3,Set.of("source"),"2","end");
        var copy=new Step("copy2","copy",List.of("source"));
        assertEquals(List.of(copy,new Step("end2","end",List.of("source","copy2"))),plan.steps());
        var evidence=Map.of("source","old");
        assertEquals("old",plan.execute(copy,evidence,read));
        assertThrows(SecurityException.class,()->plan.execute(copy,evidence,Set.of()));
        assertThrows(SecurityException.class,()->plan.execute(new Step("copy2","copy",List.of()),Map.of(),read));
        assertThrows(IllegalArgumentException.class,()->plan.execute(copy,Map.of(),read));
        assertThrows(SecurityException.class,()->runtime.compile(targets,Set.of(),3,Set.of("source"),"2","end"));
        assertThrows(IllegalArgumentException.class,()->runtime.compile(targets,read,2,Set.of("source"),"2","end"));
        assertThrows(IllegalArgumentException.class,()->runtime.compile(targets,read,3,Set.of("unknown"),"2","end"));
    }

    @Test void malformedGraphs(){
        assertThrows(IllegalArgumentException.class,()->new AgentRuntime<String>(List.of(source,source)));
        assertThrows(IllegalArgumentException.class,()->new AgentRuntime<String>(List.of(consumer))
            .compile(targets,read,10,Set.of(),"",null));
        Plugin<String> cycle=()->List.of(new Ability<>("source",List.of("copy"),read,(step,data)->""));
        assertThrows(IllegalArgumentException.class,()->new AgentRuntime<String>(List.of(cycle,consumer))
            .compile(targets,read,10,Set.of("source"),"2",null));
    }
}
