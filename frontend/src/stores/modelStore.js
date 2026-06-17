import { ref } from 'vue'
import { defineStore } from 'pinia'
import { getModelListAPI, getDefaultModelAPI } from '@/apis/model'

export const useModelStore = defineStore('model', () => {
  const modelList = ref([])

  const getModelList = async () => {
    const newModelList = []
    let res = await getDefaultModelAPI()
    newModelList.push(res.data)
    res = await getModelListAPI()
    newModelList.push(...res.data)
    modelList.value = [...newModelList]
  }

  return { modelList, getModelList }
})