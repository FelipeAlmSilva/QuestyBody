# QuestBody

Estimador de full-body tracking para VRChat no Meta Quest standalone. O app recebe as poses da cabeça e dos pulsos via OSC, estima os trackers corporais e envia os trackers virtuais de volta ao VRChat.

## Comunicação

O QuestBody anuncia automaticamente os serviços `_oscjson._tcp` e `_osc._udp` por mDNS/DNS-SD. O servidor OSCQuery expõe `/tracking/vrsystem`, que é o caminho exigido pelo VRChat para reconhecer um receptor de tracking de cabeça e pulsos. O app usa uma porta UDP livre e informa essa porta ao VRChat pelo endpoint `/?HOST_INFO`.

O VRChat precisa estar com OSC habilitado. Ao reconhecer o QuestBody, deverá exibir um aviso solicitando autorização para compartilhar os dados de tracking. Aceite esse aviso.

## Build (sem Android Studio)

Faça push no GitHub. A aba Actions (workflow `Build APK`) gera o artifact `QuestBody-debug-apk`.

## Instalar

Instale o APK pelo SideQuest, Meta Quest Developer Hub ou `adb install app-debug.apk` (Apps > Fontes desconhecidas).

## Usar

1. Abra o VRChat no Quest e habilite OSC em Action Menu > Options > OSC > Enabled.
2. Abra o QuestBody e toque em Iniciar.
3. Aguarde o VRChat reconhecer o QuestBody e aceite o aviso de compartilhamento de tracking.
4. Quando o app indicar que está recebendo poses, use Quick Menu > Calibrate FBT (T pose, dois gatilhos).

O HOST_INFO segue a especificação OSCQuery (`EXTENSIONS` é um objeto de booleanos) e a árvore expõe apenas as folhas `/tracking/vrsystem/{head,leftwrist,rightwrist}/pose`, além de `/avatar/change` e `/avatar/parameters`. A tela mostra quantos pacotes OSC chegaram e a última consulta HTTP do VRChat, para diagnóstico.

Se o app disser que o VRChat encontrou o QuestBody, mas continuar aguardando poses, a descoberta OSCQuery funcionou e o problema restante está no envio/autorização das poses pelo VRChat.

## Recursos

- Trackers: quadril, pés, peito, joelhos e cotovelos.
- Poses: sentar, pernas cruzadas, ajoelhar e deitar.
- Ajustes de altura, passo, postura, inclinação e reação do peito às mãos.
- Calibração rápida e lock body.
- Modo dança e gestos que disparam movimentos.
- Perfis por avatar.
- Parâmetros OSC opcionais para uso em avatares configurados.
