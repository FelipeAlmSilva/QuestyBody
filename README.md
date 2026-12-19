# QuestyBody

Full body estimado (cabeça + mãos) pro VRChat no Quest standalone. App 2D no próprio Quest,
fala com o VRChat via OSC em localhost (escuta 9001, envia pra 9000).

## Build (sem Android Studio)
Dê push no GitHub; a aba Actions ("Build APK") gera o artifact `QuestFBT-debug-apk`.

## Instalar
SideQuest, Meta Quest Developer Hub ou `adb install app-debug.apk` (Apps > Fontes desconhecidas).

## Usar
1. VRChat: Action Menu > Options > OSC > Enabled.
2. Abra o QuestFBT e toque em Iniciar.
3. VRChat: Quick Menu > Calibrate FBT (T pose, dois gatilhos).

## Recursos
- Trackers: 1 quadril, 2/3 pés, 4 peito, 5/6 joelhos, 7/8 cotovelos.
- Poses: sentar, pernas cruzadas, ajoelhar, deitar (costas, lado esq., lado dir.). Pelo app ou pelo parâmetro Int `QuestPose` (0 a 6).
- Sliders: passo, altura do pé, velocidade, postura, inclinação, altura, reação do peito às mãos.
- Sliders de pose (sentar/deitar): altura do quadril, alcance das pernas, abertura dos joelhos e pés.
- Calibração rápida: mede a altura pela cabeça e reposiciona os pés.
- Lock body com distância de destrave.
- Modo dança (segue o balanço da cabeça).
- Gestos -> chute, chute alto, pulo girando, pisão, tornozelos cruzados (lê GestureLeft/GestureRight).
- Perfis por avatar (troca sozinho via /avatar/change).
- Parâmetros enviados ao avatar: QFBT_Crouching (bool), QFBT_Moving (bool), QFBT_Speed, QFBT_Lean, QFBT_Pose (int), QFBT_Dancing (float).
  Pra usar, crie esses parâmetros no avatar (Expression Parameters) com os mesmos nomes e tipos.
