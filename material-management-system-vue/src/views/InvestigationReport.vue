<script setup>
defineProps({plan:{type:Object,required:true}})
const labels={
 history:'历史反馈',rank:'工具排序',replan:'调整调查计划',rechecked:'已二次核验',planner:'规划',inventory:'资源核验',operations:'业务核查',knowledge:'知识检索',reviewer:'复核',
 tenant:'租户数据',offline:'离线规则',openai:'模型推理',fallback:'降级规则',mixed:'混合模式',guard:'规则校验',
 policy:'制度检索',availability:'资源核验',orders:'业务查询',shortages:'缺货查询',overdue:'逾期查询',rooms:'会议室查询',
 approve:'通过',escalate:'转人工',finish:'结束调查',step_budget:'达到步数上限',time_budget:'达到时间上限',exhausted:'已遍历全部工具'
}
const label=value=>labels[value]??value
</script>
<template>
<div class="report">
  <strong role="status" :class="{approved:plan.status==='approved'}">{{plan.status==='approved'?'复核通过':'需要人工核对'}} · {{label(plan.mode)}}</strong>
  <p class="goal">{{plan.goal}}</p>
  <p class="answer">{{plan.answer}}</p>
  <p><b>复核意见</b>　{{plan.review}}</p>
  <small>{{plan.steps}} 步 · 模型选择 {{plan.modelCalls}} 次 · {{plan.tokens??0}} tokens · {{label(plan.stopReason)}}<template v-if="plan.durationMs!=null"> · {{plan.durationMs}} ms</template></small>
  <p v-if="plan.trace?.some(s=>s.source==='history')" class="learned">本次规划参考了同类目标的历史取证结果。展开轨迹可查看每次排序依据。</p>
  <details>
    <summary>执行轨迹（{{plan.trace?.length || 0}}）</summary>
    <ol><li v-for="(step,i) in plan.trace" :key="i">
      <b>{{label(step.agent)}} · {{label(step.action)}}</b>　<small>{{label(step.source)}}</small>
      <p>{{step.observation}}</p>
      <small v-if="step.model">{{step.model}} · 提示词 v{{step.promptRevision??0}}　</small><small v-if="step.durationMs!=null">{{step.durationMs}} ms · {{step.tokens}} tokens</small>
    </li></ol>
  </details>
  <details v-if="plan.evidence?.length">
    <summary>查看证据（{{plan.evidence.length}}）</summary>
    <p v-for="e in plan.evidence" :key="e.id"><b>[{{e.id}}] {{label(e.tool)}}</b>　{{e.content}}</p>
  </details>
  <p v-else>暂无可核实的证据</p>
</div>
</template>
<style scoped>
.learned{padding:10px;border-left:3px solid #248378;background:#edf9f6;color:#1b6059}
.report{margin:14px 0;overflow-wrap:anywhere;line-height:1.7}
.goal{color:#516972;font-size:13px}
.answer{padding:12px 14px;border-radius:10px;background:#f2f7f6;color:#153e40}
strong{display:inline-block;padding:4px 10px;border-radius:8px;background:#fff2d9;color:#874506}
.approved{background:#ddf6ef;color:#126252}
summary{cursor:pointer;color:#087467;font-weight:600;padding:9px 0}
details{border-top:1px solid #d8e2ee;margin-top:8px}
ol{padding-left:24px}
li{border-left:2px solid #93d1c6;padding-left:12px;margin:12px 0}
li::marker{color:#087f73;font-weight:600}
p{white-space:pre-line;margin:8px 0}
small{color:#51647e}
</style>
