# Regras do kotlinx.serialization, Room e OkHttp já vêm embutidas nas bibliotecas.
# Mantém os nomes das classes de DTO para mensagens de erro mais legíveis.
-keepattributes *Annotation*, InnerClasses

# Ações dos botões do widget (Glance): a classe é criada por reflexão pelo construtor vazio; sem isto o R8
# tira o construtor e o botão de atualizar não faz nada (NoSuchMethodException <init>).
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
