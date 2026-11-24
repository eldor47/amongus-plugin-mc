<script setup>
import { withBase } from 'vitepress';
import ItemIcon from './ItemIcon.vue';
import RoleGrid from './RoleGrid.vue';

/* global __PLUGIN_VERSION__, __PLUGIN_SERVER__, __PLUGIN_JAVA__, __LATEST_CHANGES__ */
const version = __PLUGIN_VERSION__;
const server = __PLUGIN_SERVER__;
const java = __PLUGIN_JAVA__;
const latest = __LATEST_CHANGES__;

const steps = [
  { item: 'ender_eye', title: 'A fresh world', text: 'Every match gets its own overworld, Nether and End. The crew has 40 minutes, unless the server says otherwise, to kill the Ender Dragon.' },
  { item: 'iron_sword', title: 'One of you is lying', text: 'The impostor kills at arm\'s length, sabotages the run and talks their way through the meetings.' },
  { item: 'writable_book', title: 'Find a body, call a meeting', text: 'Everyone is pulled into a room to argue and vote. Vote wrong and an innocent player is out.' },
  { item: 'totem_of_undying', title: 'Roles change the odds', text: 'A Sheriff who can shoot, a guardian angel, a Sniper, a Jester who wants to be voted out.' },
];
</script>

<template>
  <div class="home-extras">
    <section class="home-section">
      <h2 class="home-heading">How a match goes</h2>
      <div class="step-grid">
        <div v-for="step in steps" :key="step.title" class="mc-panel step-card">
          <div class="mc-slot"><ItemIcon :item="step.item" :size="48" /></div>
          <div class="step-title">{{ step.title }}</div>
          <p>{{ step.text }}</p>
        </div>
      </div>
    </section>

    <section class="home-section">
      <h2 class="home-heading">The roles</h2>
      <p class="home-lead">Each match deals some of these on top of crewmate and impostor. Everyone is told which roles are in the match, never who has them.</p>
      <RoleGrid />
    </section>

    <section class="home-section home-split">
      <div class="mc-panel info-panel">
        <h3>For server owners</h3>
        <ul>
          <li><strong>Server:</strong> {{ server }}</li>
          <li><strong>Java:</strong> {{ java }}</li>
          <li><strong>Other plugins needed:</strong> none</li>
          <li><strong>Current version:</strong> {{ version }}</li>
        </ul>
        <a class="mc-button" :href="withBase('/install')">Install it</a>
      </div>
      <div class="mc-panel info-panel">
        <h3>Latest changes</h3>
        <ul>
          <li v-for="entry in latest" :key="entry.anchor">
            <a :href="withBase('/changelog#' + entry.anchor)">{{ entry.title }}</a>
          </li>
        </ul>
        <a class="mc-button" :href="withBase('/changelog')">Full changelog</a>
      </div>
    </section>
  </div>
</template>
