<script setup>
import { ref, watch, nextTick } from 'vue'
import { VueFlow, Handle, Position, useVueFlow } from '@vue-flow/core'
import dagre from '@dagrejs/dagre'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'

const props=defineProps({items:Array, labels:Object, editable:Boolean})
const emit=defineEmits(['change'])
const {fitView,zoomIn,zoomOut}=useVueFlow()
const nodes=ref([]), edges=ref([]), notice=ref('')
const colors={draft:'#b56310',diagnose:'#6947be',investigate:'#6947be'}
function fit(){fitView({padding:.16,maxZoom:1.1})}
function layout(){
 const g=new dagre.graphlib.Graph().setGraph({rankdir:'LR',ranksep:64,nodesep:22}).setDefaultEdgeLabel(()=>({}))
 for(const n of props.items) g.setNode(n.id,{width:154,height:66})
 const links=[]
 for(const n of props.items) for(const from of n.after){
  g.setEdge(from,n.id)
  links.push({id:'link-'+links.length,source:from,target:n.id,type:'smoothstep',
    markerEnd:{type:'arrowclosed',color:'#547694'},style:{stroke:'#547694',strokeWidth:2}})
 }
 dagre.layout(g)
 nodes.value=props.items.map(n=>{
  const {x,y}=g.node(n.id)
  return {id:n.id,type:'task',position:{x:x-77,y:y-33},data:{tool:n.tool}}
 })
 edges.value=links
 nextTick(()=>requestAnimationFrame(fit))
}
watch(()=>props.items,()=>{notice.value='';layout()},{deep:true,immediate:true})
function connect({source,target}){
 if(!props.editable)return
 const list=props.items, a=list.find(n=>n.id===source), b=list.find(n=>n.id===target)
 if(!a||!b)return
 if(a.tool==='draft'){notice.value='草稿只能作为终点';return}
 if(b.after.includes(source)){notice.value='这两个节点已经连接';return}
 const seen=new Set([source])
 for(const id of seen)for(const prev of list.find(n=>n.id===id).after) seen.add(prev)
 if(seen.has(target)){notice.value='连接会形成循环，已取消';return}
 emit('change',target,[...b.after,source])
}
function unlink({edge}){
 if(props.editable)emit('change',edge.target,props.items.find(n=>n.id===edge.target).after.filter(id=>id!==edge.source))
}
</script>
<template>
<section class="map" aria-label="工作流依赖图">
<header><strong>{{items.length}} 个节点 · {{edges.length}} 条依赖</strong>
<button type="button" aria-label="缩小画布" @click="zoomOut()">−</button>
<button type="button" aria-label="放大画布" @click="zoomIn()">＋</button>
<button type="button" @click="fit">适应画布</button>
<button type="button" @click="layout">自动布局</button></header>
<div class="stage">
<VueFlow v-model:nodes="nodes" v-model:edges="edges" :nodes-connectable="editable" :delete-key-code="null"
 :zoom-on-scroll="false" :min-zoom=".12" :max-zoom="2" @nodes-initialized="fit" @connect="connect" @edge-double-click="unlink">
 <template #node-task="{id,data}">
  <div class="task" :style="{'--tone':colors[data.tool]||'#09796f'}">
   <Handle type="target" :position="Position.Left"/>
   <b>{{labels[data.tool]}}</b><span>{{id}}</span>
   <Handle v-if="data.tool!=='draft'" type="source" :position="Position.Right"/>
  </div>
 </template>
</VueFlow>
</div>
<footer role="status" :class="{warning:notice}">{{notice || (editable?'从右侧圆点拖到下一节点左侧，双击连线断开。位置仅供预览。':'只读模式 · 拖动查看依赖关系')}}</footer>
</section>
</template>
<style scoped>
.map{margin:14px 0;border:1px solid #d5e1eb;border-radius:14px;overflow:hidden;background:white;color:#243f56}
header,footer{display:flex;align-items:center;flex-wrap:wrap;gap:6px;padding:10px 12px;font-size:13px}
strong{margin-right:auto}
.stage{height:clamp(260px,36vh,440px);background:radial-gradient(#c7dcd9 1px,transparent 1px) 0 0/16px 16px #f3f8f7}
header button{color:#08685e;font:inherit;background:white;border:1px solid #cddedc;border-radius:7px;padding:6px 9px;cursor:pointer}
header button:hover{background:#e6f6f2}
.warning{background:#fff5df;color:#88530d}
@media(max-width:560px){header strong{flex-basis:100%}header button{flex:auto;padding:8px 5px}}
.task{box-sizing:border-box;width:154px;height:66px;border:1px solid #b9cddd;border-top:4px solid var(--tone);border-radius:10px;padding:8px 14px;background:white;box-shadow:0 3px 10px #18324b10}
.task b{display:block;font-size:14px;color:var(--tone)}
.task span{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:#597082;font:12px/20px monospace}
.task :deep(.vue-flow__handle){width:12px;height:12px;background:var(--tone);border:2px solid white}
footer{color:#49627a}
</style>
