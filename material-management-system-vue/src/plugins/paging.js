import { ref, watch, onUnmounted } from 'vue'
import { request } from './inventory'

export function fetchPage(endpoint, filters = {}, page = 1, size = 20) {
  const params = new URLSearchParams({page, size})
  for (const [key, value] of Object.entries(filters)) {
    if (value != null && value !== '') params.set(key, value)
  }
  return request(endpoint + '/page?' + params)
}

// Each list owns its request sequence, so an older search cannot replace newer results.
export function usePage(endpoint, filters) {
  const records = ref([]), total = ref(0), current = ref(1)
  const loading = ref(false), error = ref('')
  let sequence = 0
  async function refresh(page = current.value) {
    const id = ++sequence
    loading.value = true
    error.value = ''
    try {
      const result = await fetchPage(endpoint, filters(), page)
      if (id !== sequence) return
      if (page > 1 && !result.records.length) return refresh(1)
      records.value = result.records
      total.value = result.total
      current.value = page
    } catch (e) {
      if (id === sequence) {
        error.value = e.message
        records.value = []
        total.value = 0
      }
    } finally {
      if (id === sequence) loading.value = false
    }
  }
  watch(filters, (_, __, cleanup) => {
    ++sequence
    const timer = setTimeout(() => refresh(1), 260)
    cleanup(() => clearTimeout(timer))
  })
  onUnmounted(() => ++sequence)
  return {records,total,current,refresh,loading,error}
}
