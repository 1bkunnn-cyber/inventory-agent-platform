import api from './axios'
export async function request(url, method='get',data,headers){
  try {
    const {data:result}=await api({url,method,data,headers})
    if(result.code!==200) throw Error(result.message || '请求失败')
    return result.data
  } catch(e){ throw Error(e.response?.data?.message || e.message) }
}
export const warning = item => item.quantity===0?'缺货':item.lowStock?'低库存':'正常'
export const pending = row => ['待审核','PENDING'].includes(row.status)
export const dateText = time => time?.replace('T',' ').slice(0,16) || '—'
