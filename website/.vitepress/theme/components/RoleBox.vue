<script setup>
import { computed } from 'vue';
import PixelIcon from './PixelIcon.vue';
import { role, SIDES } from '../roles.js';

const props = defineProps({ id: { type: String, required: true } });
const entry = computed(() => role(props.id));
const side = computed(() => SIDES[entry.value.side]);
</script>

<template>
  <aside v-if="entry" class="mc-panel role-box">
    <div class="role-box-head">
      <div class="mc-slot"><PixelIcon :name="entry.icon" :size="48" /></div>
      <div>
        <div class="role-box-name">{{ entry.name }}</div>
        <span class="side-tag" :class="'side-' + side.color">{{ side.label }}</span>
      </div>
    </div>
    <p class="role-box-tagline">{{ entry.tagline }}</p>
    <dl class="role-box-facts">
      <template v-for="fact in entry.facts" :key="fact[0]">
        <dt>{{ fact[0] }}</dt>
        <dd v-if="fact[0] === 'Setting'"><code>{{ fact[1] }}</code> in config.yml</dd>
        <dd v-else>{{ fact[1] }}</dd>
      </template>
    </dl>
  </aside>
</template>
