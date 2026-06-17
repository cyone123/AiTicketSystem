<template>
  <el-dialog :model-value="visible" :title="isNew ? '新增模型配置' : '编辑模型配置'" width="500px"
    @update:model-value="$emit('update:visible', $event)">
    <el-form :model="form" label-width="100px" ref="formRef">
      <el-form-item label="ID" v-if="!isNew" prop="id">
        <span>{{ form.id }}</span>
      </el-form-item>
      <el-form-item label="模型类型" prop="type">
        <el-select v-model="form.type" v-if="isNew">
          <el-option label="OpenAI" value="openai" />
          <el-option label="Ollama" value="ollama" />
        </el-select>
        <span v-else>{{ form.type }}</span>
      </el-form-item>
      <el-form-item label="名称" prop="modelId">
        <el-input v-model="form.modelId" />
      </el-form-item>
      <el-form-item label="Base URL" prop="baseUrl">
        <el-input v-model="form.baseUrl" placeholder="例如：https://api.openai.com" />
      </el-form-item>
      <el-form-item label="API Key" prop="apiKey">
        <el-input v-model="form.apiKey" type="password" show-password />
      </el-form-item>

      <el-form-item label="模型" prop="modelName">
        <el-input v-model="form.modelName" placeholder="例如：gpt-4-turbo" />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="$emit('update:visible', false)">取消</el-button>
      <el-button type="primary" @click="submitForm">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, watch, computed, onMounted } from 'vue';
import { getModelDetailAPI } from '@/apis/model';

const props = defineProps({
  visible: Boolean,
  modelData: Object // 父组件传入的 currentModelData
});

const emit = defineEmits(['update:visible', 'save-config']);

const form = ref({});
const isNew = computed(() => !props.modelData);

watch(() => props.modelData, async (newVal) => {
    // 当父组件传入数据时，更新表单
    if (newVal) {
        const res = await getModelDetailAPI(newVal.id)
        form.value = res.data
    }
}, { immediate: true });

watch(() => props.visible, (newVal) => {
  if (!newVal) {
    form.value = {}
  }
})


const submitForm = () => {
    // ⚠️ 表单验证逻辑 (使用 formRef.value.validate())
    // ...
    
    // 触发父组件的保存事件
    emit('save-config', form.value);
};
</script>