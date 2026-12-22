package org.mms.agent;

import java.util.*;

public final class AgentRuntime<R> {
    public interface Plugin<R> { List<Ability<R>> abilities(); }
    public interface Handler<R> { R run(Step step,Map<String,R> evidence); }
    public record Ability<R>(String name,List<String> requires,Set<String> permissions,Handler<R> handler){
        public Ability {
            requires=List.copyOf(requires);
            permissions=Set.copyOf(permissions);
            Objects.requireNonNull(handler);
            if(name.isBlank() || new HashSet<>(requires).size()!=requires.size())
                throw new IllegalArgumentException("Invalid ability: "+name);
        }
    }
    public record Step(String id,String tool,List<String> after){
        public Step { after=List.copyOf(after); }
    }
    private final Map<String,Ability<R>> registry=new LinkedHashMap<>();

    public AgentRuntime(List<Plugin<R>> plugins){
        for(var plugin:plugins)for(var ability:plugin.abilities())
            if(registry.putIfAbsent(ability.name(),ability)!=null)
                throw new IllegalArgumentException("Duplicate ability: "+ability.name());
    }

    public final class Plan {
        private final List<Step> steps;
        private final Set<String> permissions;
        private Plan(List<Step> steps,Set<String> permissions){
            this.steps=List.copyOf(steps);
            this.permissions=Set.copyOf(permissions);
        }
        public List<Step> steps(){ return steps; }
        public R execute(Step step,Map<String,R> evidence,Set<String> grants){
            if(!grants.containsAll(permissions) || !steps.contains(step))
                throw new SecurityException("Unauthorized step");
            var inputs=Map.copyOf(evidence);
            if(!inputs.keySet().equals(Set.copyOf(step.after())))
                throw new IllegalArgumentException("Evidence mismatch");
            return Objects.requireNonNull(registry.get(step.tool()).handler().run(step,inputs));
        }
    }

    /** Budget includes reused nodes and the optional terminal. */
    public Plan compile(List<String> targets,Set<String> grants,int budget,
                        Set<String> reuse,String suffix,String terminal){
        if(targets.isEmpty() || budget<1 || (!reuse.isEmpty() && suffix.isBlank()))
            throw new IllegalArgumentException("Invalid plan options");
        var resolved=new LinkedHashMap<String,String>();
        var seen=new HashSet<String>();
        var permissions=new HashSet<String>();
        var steps=new ArrayList<Step>();
        class Compiler {
            String visit(String name){
                if(resolved.containsKey(name))return resolved.get(name);
                if(!seen.add(name))throw new IllegalArgumentException("Cycle: "+name);
                if(seen.size()>budget)throw new IllegalArgumentException("Node budget exceeded");
                var ability=registry.get(name);
                if(ability==null)throw new IllegalArgumentException("Unknown ability: "+name);
                permissions.addAll(ability.permissions());
                if(!grants.containsAll(permissions))throw new SecurityException("Denied: "+name);
                var deps=ability.requires().stream().map(this::visit).toList();
                if(name.equals(terminal))deps=List.copyOf(resolved.values());
                String id=reuse.contains(name)?name:name+suffix;
                if(!id.equals(name) && registry.containsKey(id))
                    throw new IllegalArgumentException("Ambiguous step: "+id);
                if(!reuse.contains(name))steps.add(new Step(id,name,deps));
                resolved.put(name,id);
                return id;
            }
        }
        var compiler=new Compiler();
        targets.forEach(compiler::visit);
        if(terminal!=null){
            if(seen.contains(terminal) || reuse.contains(terminal))
                throw new IllegalArgumentException("Invalid terminal");
            compiler.visit(terminal);
        }
        if(!resolved.keySet().containsAll(reuse))throw new IllegalArgumentException("Unreachable reuse");
        return new Plan(steps,permissions);
    }
}