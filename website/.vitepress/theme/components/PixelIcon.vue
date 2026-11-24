<script setup>
import { computed } from 'vue';
import { rects } from '../icons.js';

const props = defineProps({
  name: { type: String, required: true },
  size: { type: Number, default: 48 },
});
const shapes = computed(() => rects(props.name));
</script>

<template>
  <svg class="pixel-icon" :width="size" :height="size" viewBox="0 0 12 12" shape-rendering="crispEdges" aria-hidden="true">
    <rect v-for="(r, i) in shapes" :key="i" :x="r.x" :y="r.y" :width="r.width" height="1" :fill="r.fill" />
  </svg>
</template>
