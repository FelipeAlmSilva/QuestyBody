# QuestyBody

Estimador de full-body tracking para VRChat no Meta Quest standalone. O app recebe as poses da cabeça e dos pulsos via OSC, estima os trackers corporais e envia os trackers virtuais de volta ao VRChat.

## Comunicação

O QuestyBody anuncia automaticamente os serviços `_oscjson._tcp` e `_osc._udp` por mDNS/DNS-SD. O servidor OSCQuery expõe `/tracking/vrsystem`, que é o caminho exigido pelo VRChat para reconhecer um receptor de tracking de cabeça e pulsos. O app usa uma porta UDP livre e informa essa porta ao VRChat pelo endpoint `/?HOST_INFO`.

O VRChat precisa estar com OSC habilitado. Ao reconhecer o QuestyBody, deverá exibir um aviso solicitando autorização para compartilhar os dados de tracking. Aceite esse aviso.

## Build (sem Android Studio)

Faça push no GitHub. A aba Actions (workflow `Build APK`) gera o artifact `QuestyBody-debug-apk`.

## Instalar

Instale o APK pelo SideQuest, Meta Quest Developer Hub ou `adb install app-debug.apk` (Apps > Fontes desconhecidas).

## Usar

1. Abra o VRChat no Quest e habilite OSC em Action Menu > Options > OSC > Enabled.
2. Abra o QuestyBody e toque em Iniciar.
3. Aguarde o VRChat reconhecer o QuestyBody e aceite o aviso de compartilhamento de tracking.
4. Quando o app indicar que está recebendo poses, use Quick Menu > Calibrate FBT (T pose, dois gatilhos).

O HOST_INFO segue a especificação OSCQuery (`EXTENSIONS` é um objeto de booleanos) e a árvore expõe apenas as folhas `/tracking/vrsystem/{head,leftwrist,rightwrist}/pose`, além de `/avatar/change` e `/avatar/parameters`. A tela mostra quantos pacotes OSC chegaram e a última consulta HTTP do VRChat, para diagnóstico.

Se o app disser que o VRChat encontrou o QuestyBody, mas continuar aguardando poses, a descoberta OSCQuery funcionou e o problema restante está no envio/autorização das poses pelo VRChat.

## Recursos

- Trackers: quadril, pés, peito, joelhos e cotovelos.
- Poses: sentar, pernas cruzadas, ajoelhar e deitar.
- Ajustes de altura, passo, postura, inclinação e reação do peito às mãos.
- Calibração rápida e lock body.
- Modo dança e gestos que disparam movimentos.
- Perfis por avatar.
- Parâmetros OSC opcionais para uso em avatares configurados.

## Visualizador e simulador (0.4)

Botão **Visualizador / simulador do esqueleto** na tela principal. Mostra o corpo estimado de frente, de lado e de cima,
com os eixos de rotação do quadril (verde = pra cima do corpo, azul = pra frente), e roda sem VRChat e até sem Quest
(o APK também instala num celular Android).

- **Simulador:** alimenta o estimador com cabeça e mãos falsas. Tem cenários prontos (andar, girar, agachar, sentar,
  deitar, chutes, dança...) e controle manual (altura da cabeça, andar, girar, mãos, pose). Os ajustes da tela principal valem aqui.
- **Ao vivo:** mostra o que o serviço está mandando pro VRChat agora.
- **Verificações automáticas:** pés no chão, pernas alcançáveis, joelho dobrando pra frente, eixos apontando pra cabeça,
  sem NaN, sem teletransporte. O botão "Rodar todos os cenários" faz isso de uma vez.
- Os mesmos testes rodam sem Android em `tools/headless` e no GitHub Actions (job `estimator-tests`).

Limite: o visualizador valida a geometria e a convenção de rotação do Unity. Ele não substitui testar no VRChat,
que pode interpretar os trackers de um jeito diferente.

## Notas da versão 0.6 (estabilidade e estimativa)

- **Yaw do tronco sem rotação fantasma:** olhar para os lados apenas com a cabeça não gira mais o quadril depois de um atraso. O yaw do HMD é ambíguo; a orientação do tronco continua sendo inferida pelos controles/mãos e pelo deslocamento.
- **Perda de controle:** posições das mãos deixam de ser usadas após 500 ms sem atualização, evitando que uma mão desconectada mantenha a direção corporal congelada.
- **Perfis protegidos:** valores inválidos (NaN/infinito) e extremos são normalizados ao carregar configurações; gestos e mãos são limitados aos intervalos suportados.
- **OSC mais defensivo:** parser valida limites, padding e tamanhos de bundles; pacotes truncados são ignorados. Testes cobrem mensagens, bundles e dados malformados.
- **Ciclo de vida do serviço:** sockets UDP são fechados também em exceções; uma falha inesperada encerra o serviço em vez de deixar a flag de execução presa.
- **Testes:** o estimador e o protocolo OSC passam nos cenários headless em 37, 50 e 90 Hz.

## Inspirações e limites técnicos

O projeto usa como referências de produto a calibração rápida, o ajuste de poses, a suavização de transições e a estimativa matemática sem câmera do Standable; e a integração nativa com Quest/VRChat por OSC e a ideia de perfis do CrystalVR. O repositório FullBodyPoseEstimation é uma referência para a possibilidade de adicionar estimativa visual (BlazePose/MoveNet), mas sua implementação é Unity/C# e depende de câmera, Kinect ou múltiplas câmeras. Esta versão Kotlin continua sendo um estimador sem câmera, baseado em HMD + controles; não incorpora nem redistribui código desses projetos. O repositório de referência declara licença GPL-3.0; esta atualização foi implementada separadamente, sem copiar seus arquivos.

## Notas da versão 0.5 (correções do teste no Quest)

- **Parar e iniciar com o jogo aberto:** o Iniciar logo depois do Parar deixava o loop antigo "reviver" (a flag voltava a true antes dele notar) e ficavam dois anunciando ao VRChat. Agora cada Iniciar tem um número de execução, o anterior termina antes do novo começar, e o cancelamento do mDNS é aguardado. Se o VRChat achar o app mas nunca mandar poses, o app reanuncia sozinho (até 4 vezes, com nome novo); também há o botão **Reanunciar ao VRChat**.
- **Corpo não gira mais junto com a cabeça:** o quadril sai do pescoço (não dos olhos) e a direção do corpo usa a linha entre as mãos como âncora. Só a cabeça gira = o corpo fica, e volta sozinho se tinha saído do lugar. Virar de verdade (cabeça longe por ~1 s) ainda gira o corpo. Vale em pé, na cadeira e no chão.
- **Inclinar sem dar passo:** até ~40 cm de inclinação o quadril acompanha só 40% e os pés ficam fixos. Inclinar pra frente também não é mais confundido com sentar.
- **Pés simétricos:** parado, se um pé ficou à frente do outro, o app acerta um de cada vez.
- **Perna cruzada:** tornozelos passam do centro e ficam um por cima do outro, fora do chão.
- **Braços:** T-pose e braço relaxado pra baixo ficam retos (cotovelo na linha ombro-mão); o ombro e o cotovelo não dão mais tranco ao aproximar o braço do corpo.
- **Detecção de pose mais rápida:** sentar em 0,5 s; chão/agachado em 0,9 s.
- **Suavizar troca de poses** (liga/desliga + duração) evita o snap entre poses.
- Novos cenários de teste que reproduzem esses bugs e viram verificação automática (olhar pros lados com as mãos paradas, inclinar sem andar, parar com pés simétricos).

## Notas da versão 0.4

- Visualizador, simulador e testes automáticos.
- Quadril um pouco mais baixo em pé (a perna nunca fica 100% travada reta), alcance das pernas limitado.
- Pulo girando: as pernas giram junto com o corpo.
- Chute e chute alto estendem a perna a partir do quadril; o joelho dobra pra cima.
- Joelhos e cotovelos têm limite de velocidade (nada de teletransporte).
- Pose automático: deita na hora se a cabeça está no chão; sentar/cruzado esperam a cabeça parar de descer.
- Ao deitar, a direção do corpo vem da última direção em que você estava em pé (o yaw do headset é instável olhando pra cima).

## Notas da versão 0.3

- Pés: corrigido o loop de passos (o limite de alcance usava distância 3D e estava sempre estourado, então o pé nunca parava).
- Inclinação do corpo agora vem da posição da cabeça em relação aos pés, e não mais um valor fixo de ~6 graus.
- Peito: a reação às mãos só acontece com as mãos juntas (antes, na T-pose da calibração, ela deslocava o peito).
- Padrões novos: joelhos e cotovelos desligados (trackers estimados costumam distorcer o IK do VRChat) e reação do peito em 0%. Perfis antigos são migrados uma vez.
- Pose Automático: parado por 2 s com a cabeça baixa vira sentado (cadeira), no chão (pernas cruzadas) ou deitado. Em pé de novo quando a cabeça sobe.
- Ombros acompanham a inclinação do tronco e deslizam um pouco quando a mão passa do alcance.


## Fix8 — estabilidade dos eixos dos trackers

- Adicionado `AxisLock.kt`: limita os graus de liberdade não observados por tracker (roll bloqueado em postura ereta; joelhos/cotovelos mantêm yaw; pés preservam rotações especiais ao cruzar as pernas e ao deitar).
- Aplicado limite de velocidade angular e continuidade pelo caminho angular mais curto em torno de +/-180 graus. O yaw permanece alinhado com as posições para não criar atraso durante giros.
- Removida a dependência do yaw da cabeça para girar o tronco: olhar para os lados não deve torcer quadril e trackers. A direção corporal continua vindo dos controles e do deslocamento real.
- Adicionados testes headless específicos para travas de eixo, poses especiais e continuidade angular.
- Versão do app: 0.7 (versionCode 7).

Validação executada localmente: compilação Kotlin headless e cenários a 37, 50 e 90 Hz, incluindo estresse aleatório de 90 segundos; 0 verificações falhas em cada frequência. Ainda requer teste no headset/VRChat para confirmar o comportamento visual real.
