import { createApp } from 'vue'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'

import App from './App.vue'
import router from './router'
import { pinia } from './stores/pinia'
import { installSessionRecovery } from './stores/auth'
import './assets/main.css'
import './assets/conversations.css'

const app = createApp(App)

app.use(pinia)
installSessionRecovery(() => { void router.replace('/login') })
app.use(router)
app.use(ElementPlus)

app.mount('#app')
