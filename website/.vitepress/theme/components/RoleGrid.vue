<script setup>
import { computed } from 'vue';
import { withBase } from 'vitepress';
import PixelIcon from './PixelIcon.vue';
import { ROLES, SIDES } from '../roles.js';

// side: show only that side's roles; without it, every side under its own heading.
const props = defineProps({ side: { type: String, default: '' } });
const groups = computed(() => Object.keys(SIDES)
  .filter(key => !props.side || key === props.side)
  .map(key => ({ key, ...SIDES[key], roles: ROLES.filter(entry => entry.side === key) })));
</script>

<template>
  <div class="role-grid-wrap">
    <section v-for="group in groups" :key="group.key" class="role-group">
      <h3 v-if="!side" class="role-group-title" :class="'text-' + group.color">{{ group.label }}</h3>
      <div class="role-grid">
        <a v-for="entry in group.roles" :key="entry.id" class="mc-panel role-card" :href="withBase('/roles/' + entry.id)">
          <div class="mc-slot"><PixelIcon :name="entry.icon" :size="40" /></div>
          <div class="role-card-text">
            <div class="role-card-name">{{ entry.name }}</div>
            <div class="role-card-tagline">{{ entry.tagline }}</div>
          </div>
        </a>
      </div>
    </section>
  </div>
</template>
