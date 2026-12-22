package org.mms.ai;

import java.util.List;
import java.util.Map;

public interface AgentTools {
    record Spec(String name, String description, Map<String,Object> parameters, boolean managerOnly) {}
    record Call(String name, Map<String,Object> args) {}
    record Actor(long id, boolean manager) {}
    record Result(String answer, List<Map<String,Object>> evidence, Map<String,Object> context, Map<String,Object> draft) {}
    List<Spec> specs();
    List<Call> plan(String message, Map<String,Object> context);
    default List<Call> observe(Call call,Result result,Actor actor) { return List.of(); }
    Result execute(Call call, Actor actor);
}
