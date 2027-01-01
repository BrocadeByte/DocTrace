<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { EditorView, lineNumbers, keymap, highlightActiveLine } from '@codemirror/view'
import { EditorState } from '@codemirror/state'
import { history, historyKeymap, defaultKeymap, indentWithTab } from '@codemirror/commands'
import { defaultHighlightStyle, syntaxHighlighting, bracketMatching } from '@codemirror/language'
import { html } from '@codemirror/lang-html'
import { css } from '@codemirror/lang-css'

const value = defineModel<string>({ required: true })
const props = defineProps<{ language: 'html' | 'css' }>()
const host = ref<HTMLElement>()
let view: EditorView | undefined

onMounted(() => {
  view = new EditorView({
    parent: host.value!,
    state: EditorState.create({
      doc: value.value,
      extensions: [
        lineNumbers(), history(), highlightActiveLine(), EditorView.lineWrapping, bracketMatching(),
        keymap.of([...defaultKeymap, ...historyKeymap, indentWithTab]),
        syntaxHighlighting(defaultHighlightStyle), props.language === 'html' ? html() : css(),
        EditorView.updateListener.of(update => {
          if (update.docChanged) value.value = update.state.doc.toString()
        }),
      ],
    }),
  })
})
watch(value, text => {
  if (view && text !== view.state.doc.toString())
    view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: text } })
})
onUnmounted(() => view?.destroy())
</script>

<template><div ref="host" class="code" /></template>
<style scoped>
.code { border: 1px solid var(--border-default); overflow: hidden; border-radius: 8px; font-size: 13px; }
.code :deep(.cm-editor) { height: 100%; }
.code :deep(.cm-scroller) { overflow: auto; }
</style>
