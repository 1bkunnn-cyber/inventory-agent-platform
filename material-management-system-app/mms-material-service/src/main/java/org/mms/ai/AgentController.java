package org.mms.ai;

import jakarta.servlet.http.HttpServletResponse;
import org.mms.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.mms.ai.AgentStore.Run;
import static org.mms.ai.AgentTools.Actor;

@RestController
@RequestMapping("/api/ai/runs")
public class AgentController {
    private final CurrentUser user;
    private final AgentRuntime runtime;
    private final AgentStore store;

    AgentController(CurrentUser user,AgentRuntime runtime,AgentStore store) {
        this.user=user;
        this.runtime=runtime;
        this.store=store;
    }
    private Actor actor() {
        var u=user.user();
        return new Actor(u.getId(),"MANAGER".equals(u.getRole()));
    }
    record Input(String message,String conversationId,String parentRunId,boolean forceModel) {}

    @PostMapping
    public Run start(@RequestBody Input input) {
        return runtime.start(actor(),input.message(),input.conversationId(),input.parentRunId(),input.forceModel());
    }
    @GetMapping
    public List<Run> history() { return store.history(actor()); }

    @GetMapping("/{id}")
    public Run get(@PathVariable("id") String id) { return store.get(actor(),id,false).run; }

    @PostMapping("/{id}/cancel")
    public Run cancel(@PathVariable("id") String id) { return runtime.cancel(actor(),id); }

    @PostMapping("/{id}/confirm")
    public Run confirm(@PathVariable("id") String id) { return runtime.confirm(actor(),id); }

    @PostMapping("/{id}/resume")
    public Run resume(@PathVariable("id") String id) { return runtime.resume(actor(),id); }

    @GetMapping(value="/{id}/events",produces="text/event-stream")
    public SseEmitter events(@PathVariable("id") String id,HttpServletResponse response) {
        Actor actor=actor();
        var first=store.get(actor,id,false);
        response.setHeader("X-Accel-Buffering","no");
        response.setHeader("Cache-Control","no-store");
        var stream=new SseEmitter(35000L);
        var closed=new AtomicBoolean();
        stream.onCompletion(()->closed.set(true));
        stream.onTimeout(()->closed.set(true));
        Thread.startVirtualThread(()->{
            try {
                var entry=first;
                int version=-1;
                while (!closed.get()) {
                    boolean done=!"RUNNING".equals(entry.run.status);
                    if (version!=entry.version || done) {
                        store.check(actor);
                        stream.send(SseEmitter.event().name("run").id(String.valueOf(entry.version)).data(entry.run));
                        version=entry.version;
                    }
                    if (done) break;
                    Thread.sleep(300);
                    entry=store.get(actor,id,false);
                }
                stream.complete();
            } catch (Exception disconnected) {
                stream.completeWithError(disconnected);
            }
        });
        return stream;
    }
}
