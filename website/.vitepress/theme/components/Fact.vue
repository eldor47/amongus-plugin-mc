<script setup>
/* global __PLUGIN_VERSION__, __PLUGIN_SERVER__, __PLUGIN_JAVA__ */
// A fact about the current release, taken from the repository when the site is built, so pages
// that name the version or the jar never fall behind.
const props = defineProps({ name: { type: String, required: true } });
const facts = {
  version: __PLUGIN_VERSION__,
  server: __PLUGIN_SERVER__,
  java: __PLUGIN_JAVA__,
  jar: 'speedrunimpostor-' + __PLUGIN_VERSION__ + '.jar',
};
</script>

<template><component :is="name === 'jar' ? 'code' : 'span'">{{ facts[name] }}</component></template>
