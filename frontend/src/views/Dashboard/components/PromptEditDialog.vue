<template>
  <el-dialog
    :model-value="visible"
    :title="form.id ? '编辑提示词模板' : '新增提示词模板'"
    width="600px"
    @update:model-value="$emit('update:visible', $event)"
  >
    <el-form :model="form" label-width="80px">
      <el-form-item label="标题" prop="title">
        <el-input v-model="form.title" />
      </el-form-item>
      
      <el-form-item label="标签" prop="tags">
        <el-input v-model="tagString" placeholder="例如：数据处理, 结构化" />
      </el-form-item>

      <el-form-item label="内容" prop="content">
        <el-input 
          v-model="form.content" 
          type="textarea" 
          :rows="10" 
          placeholder="请输入完整的提示词模板内容..." 
        />
      </el-form-item>
    </el-form>

    <template #footer>
      <el-button @click="$emit('update:visible', false)">取消</el-button>
      <el-button type="primary" @click="submitForm">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, watch } from 'vue';

// ... (逻辑类似于 ModelDetailDialog.vue)
// 核心：
// 1. watch props.promptData 并将其赋值给 form.value
// 2. submitForm 时，将 form.value emit 给父组件
// 3. 处理标签数组和字符串的转换
const props = defineProps({
  visible: { type: Boolean },
  promptData: { type: Object }
});

const form = ref({})
const tagString = ref('')

const emit = defineEmits(['update:visible', 'save-prompt'])

const submitForm = () => {
  form.value.tags = tagString.value
    .split(/[,，]/)
    .map(tag => tag.trim())
    .filter(Boolean)
  emit('save-prompt', form.value)
}

watch(() => props.promptData, async (newVal) => {
    // 当父组件传入数据时，更新表单
    if (newVal) {
        form.value = newVal
        tagString.value = Array.isArray(newVal.tags) ? newVal.tags.join(', ') : (newVal.tags || '')
    }
}, { immediate: true });

watch(() => props.visible, (newVal) => {
  if (!newVal) {
    form.value = {}
    tagString.value = ''
  }
})

</script>