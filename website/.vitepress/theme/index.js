import DefaultTheme from 'vitepress/theme';
import ItemIcon from './components/ItemIcon.vue';
import RoleBox from './components/RoleBox.vue';
import RoleGrid from './components/RoleGrid.vue';
import HomeExtras from './components/HomeExtras.vue';
import Fact from './components/Fact.vue';
import Shot from './components/Shot.vue';
import './custom.css';

export default {
  extends: DefaultTheme,
  enhanceApp({ app }) {
    app.component('ItemIcon', ItemIcon);
    app.component('RoleBox', RoleBox);
    app.component('RoleGrid', RoleGrid);
    app.component('HomeExtras', HomeExtras);
    app.component('Fact', Fact);
    app.component('Shot', Shot);
  },
};
