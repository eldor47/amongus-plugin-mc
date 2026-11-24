<script setup>
import { withBase } from 'vitepress';

// A Minecraft item, by its id: the game's own 16 by 16 texture from public/items, drawn large
// with its pixels kept sharp.
defineProps({
  item: { type: String, required: true },
  size: { type: Number, default: 48 },
});
</script>

<template>
  <img class="item-icon" :src="withBase('/items/' + item + '.png')" :width="size" :height="size" alt="" :title="'minecraft:' + item" />
</template>
