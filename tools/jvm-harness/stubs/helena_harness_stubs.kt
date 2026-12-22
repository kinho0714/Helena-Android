// Classes de UI do app substituídas no harness apenas para resolver referências de tipo (Class<*>).
package br.com.helena
class MainActivity
// Substituto de tipo do orquestrador (depende do navegador e não é compilado no harness).
internal class HelenaOrchestrator(context: android.content.Context, chat: HelenaChat)
