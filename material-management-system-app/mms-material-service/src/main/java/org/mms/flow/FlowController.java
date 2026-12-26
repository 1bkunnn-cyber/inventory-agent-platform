package org.mms.flow;

import org.mms.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DuplicateKeyException;
import java.util.Map;

@RestController
@RequestMapping("/api/flow")
public class FlowController {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(FlowController.class);
    private final FlowService service;
    private final CurrentUser user;
    public FlowController(FlowService service,CurrentUser user){
        this.service=service;
        this.user=user;
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> error(ResponseStatusException e){
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",String.valueOf(e.getReason())));
    }
    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate(){
        return ResponseEntity.status(409).body(Map.of("message","记录已存在"));
    }
    @GetMapping("/tenants")
    public Object tenants(){
        return service.tenants(user.id());
    }
    @PostMapping("/tenants")
    public Object tenant(@RequestBody Map<String,Object> body){
        return service.tenant(user.id(),body);
    }
    @GetMapping("/{t}/members")
    public Object members(@PathVariable("t") long t){
        return service.members(user.id(),t);
    }
    @PostMapping("/{t}/members")
    public Object member(@PathVariable("t") long t, @RequestBody Map<String,Object> body){
        return service.member(user.id(),t,body);
    }
    @GetMapping("/{t}/members/history")
    public Object memberHistory(@PathVariable("t") long t,
            @RequestParam(value="before",defaultValue="9223372036854775807") long before){
        return service.memberHistory(user.id(),t,before);
    }
    @DeleteMapping("/{t}/members/{id}")
    public Object removeMember(@PathVariable("t") long t,@PathVariable("id") long id,
            @RequestParam(value="revision",required=false) Long revision){
        if(revision==null || revision<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请刷新后提交成员版本");
        return service.removeMember(user.id(),t,id,revision);
    }
    @GetMapping("/{t}/resources")
    public Object resources(@PathVariable("t") long t){
        return service.resources(user.id(),t);
    }
    @PostMapping("/{t}/resources")
    public Object resource(@PathVariable("t") long t, @RequestBody Map<String,Object> body){
        return service.resource(user.id(),t,body);
    }
    @GetMapping("/{t}/counts")
    public Object counts(@PathVariable("t") long t){
        return service.counts(user.id(),t);
    }
    @PostMapping("/{t}/resources/{id}/counts")
    public Object beginCount(@PathVariable("t") long t,@PathVariable("id") long id,@RequestBody Map<String,Object> body){
        return service.beginCount(user.id(),t,id,body);
    }
    @PostMapping("/{t}/counts/{id}")
    public Object decideCount(@PathVariable("t") long t,@PathVariable("id") long id,@RequestBody Map<String,Object> body){
        long start=System.nanoTime();
        try {
            var result=service.decideCount(user.id(),t,id,body);
            if ("APPROVE".equals(body.get("action")) && "APPROVED".equals(result.get("status")))
                LOG.info("stock_count_review tenant={} count={} outcome=approved duration_ms={}",t,id,(System.nanoTime()-start)/1_000_000);
            return result;
        } catch (org.springframework.dao.DataAccessException error) {
            LOG.error("stock_count_review tenant={} count={} outcome=rollback duration_ms={}",t,id,(System.nanoTime()-start)/1_000_000);
            throw error;
        }
    }
    @GetMapping("/{t}/resources/{id}/ledger")
    public Object ledger(@PathVariable("t") long t,@PathVariable("id") long id,
            @RequestParam(value="before",defaultValue="9223372036854775807") long before){
        return service.ledger(user.id(),t,id,before);
    }
    @PostMapping("/{t}/commands/receipt")
    public Object receipt(@PathVariable("t") long t,@RequestParam(value="documentId",required=false) Long id,
                          @RequestBody Map<String,Object> body){
        return service.receipt(user.id(),t,id,body);
    }
    @GetMapping("/{t}/documents")
    public Object documents(@PathVariable("t") long t){
        return service.documents(user.id(),t);
    }
    @GetMapping("/{t}/documents/page")
    public Object documentPage(@PathVariable("t") long t,
            @RequestParam(value="queue",defaultValue="all") String queue,
            @RequestParam(value="q",defaultValue="") String q,
            @RequestParam(value="before",required=false) Long before,
            @RequestParam(value="limit",defaultValue="20") int limit){
        return service.documentPage(user.id(),t,queue,q,before,limit);
    }
    @PostMapping("/{t}/documents")
    public Object create(@PathVariable("t") long t, @RequestBody Map<String,Object> body){
        return service.create(user.id(),t,body);
    }
    @PostMapping("/{t}/documents/{id}/actions")
    public Object act(@PathVariable("t") long t, @PathVariable("id") long id, @RequestBody Map<String,Object> body){
        return service.act(user.id(),t,id,body);
    }
    @GetMapping("/{t}/documents/{id}/audit")
    public Object audit(@PathVariable("t") long t, @PathVariable("id") long id){
        return service.audit(user.id(),t,id);
    }
    @GetMapping("/{t}/events")
    public Object events(@PathVariable("t") long t){
        return service.events(user.id(),t);
    }
    @PostMapping("/{t}/events/{id}/retry")
    public Object retry(@PathVariable("t") long t, @PathVariable("id") long id){
        return service.retry(user.id(),t,id);
    }
    @GetMapping("/{t}/inbox")
    public Object inbox(@PathVariable("t") long t){
        return service.inbox(user.id(),t);
    }
}
