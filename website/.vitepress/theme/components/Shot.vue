<script setup>
// A screenshot from the game, by its file name in website/shots. Until that file is there, a
// frame says what the picture is going to show, so a page can be written before it is taken.
import { computed } from 'vue';

const files = import.meta.glob('../../../shots/*.{png,jpg,jpeg,webp}', { eager: true, query: '?url', import: 'default' });
const props = defineProps({
  file: { type: String, required: true },
  alt: { type: String, required: true },
});
const url = computed(() => {
  const stem = props.file.replace(/\.[a-z]+$/i, '');
  const found = Object.keys(files).find(key => key.split('/').pop().replace(/\.[a-z]+$/i, '') === stem);
  return found ? files[found] : null;
});
</script>

<template>
  <figure class="shot">
    <img v-if="url" :src="url" :alt="alt" loading="lazy" />
    <div v-else class="shot-missing" role="img" :aria-label="alt">
      <span class="shot-label">Screenshot to come</span>
      <span class="shot-alt">{{ alt }}</span>
    </div>
    <figcaption><slot /></figcaption>
  </figure>
</template>

<style scoped>
.shot {
  margin: 20px 0 24px;
}
.shot img {
  display: block;
  width: 100%;
  height: auto;
  image-rendering: auto;
}
.shot-missing {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 180px;
  padding: 24px 16px;
  text-align: center;
  border: 2px dashed var(--vp-c-divider);
  background: var(--vp-c-bg-soft);
}
.shot-label {
  font-family: 'Pixelify Sans', var(--vp-font-family-base);
  font-size: 15px;
  color: var(--vp-c-text-3);
  text-transform: uppercase;
  letter-spacing: 0.06em;
}
.shot-alt {
  max-width: 46ch;
  color: var(--vp-c-text-2);
  font-size: 14px;
}
.shot figcaption {
  margin-top: 8px;
  font-size: 14px;
  color: var(--vp-c-text-2);
}
.shot figcaption:empty {
  display: none;
}
</style>
