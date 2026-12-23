# Testes do estimador (sem Android e sem VRChat)

Compila o estimador na JVM e roda os cenários do simulador (andar, agachar, sentar, deitar, chutes, dança)
com testes do protocolo OSC (mensagens, bundles e pacotes truncados) e verificações automáticas: pernas alcançáveis, pés no chão, joelho dobrando pra frente, eixos de rotação
apontando pra cabeça, sem NaN e sem teletransporte. É o mesmo código do botão "Rodar todos os cenários" do app.

```
# na raiz do repositório, com kotlinc no PATH
SRC=app/src/main/java/dev/felpipi/questfbt
kotlinc $SRC/Vec.kt $SRC/Cfg.kt $SRC/Shared.kt $SRC/BodyEstimator.kt $SRC/AxisLock.kt $SRC/Rig.kt $SRC/Sanity.kt $SRC/Sim.kt $SRC/Osc.kt \
        tools/headless/Stub.kt tools/headless/TestMain.kt -include-runtime -d test.jar
java -jar test.jar 50            # todos os cenários a 50 Hz
java -jar test.jar 50 Andar      # só os que têm "Andar" no nome
java -Ddump=1 -jar test.jar 50   # grava out/*.json
python3 tools/headless/render.py # desenha out/*.json em A.png..D.png (precisa de matplotlib)
```
