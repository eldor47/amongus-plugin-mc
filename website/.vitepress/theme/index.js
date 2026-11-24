import DefaultTheme from 'vitepress/theme';
import PixelIcon from './components/PixelIcon.vue';
import RoleBox from './components/RoleBox.vue';
import RoleGrid from './components/RoleGrid.vue';
import HomeExtras from './components/HomeExtras.vue';
import Fact from './components/Fact.vue';
import './custom.css';

export default {
  extends: DefaultTheme,
  enhanceApp({ app }) {
    app.component('PixelIcon', PixelIcon);
    app.component('RoleBox', RoleBox);
    app.component('RoleGrid', RoleGrid);
    app.component('HomeExtras', HomeExtras);
    app.component('Fact', Fact);
  },
};
