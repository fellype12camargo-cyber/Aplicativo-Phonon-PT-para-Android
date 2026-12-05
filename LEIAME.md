# Phonon PT para Android — versão 2.1.2

Motor de voz (TTS) do Android com as vozes neurais em português do **Phonon (Gradium)**.
Ele funciona sem internet e é feito para leitores de tela como TalkBack, Jieshuo e Prudence.
O app segue a mesma lógica do add-on Phonon PT para NVDA.

## Onde ficam as configurações

O app **não aparece na gaveta de apps** (a não ser que você ligue **Mostrar ícone na tela inicial** nas configurações). Depois de instalar:

1. Abra **Configurações › Acessibilidade › Saída de texto para fala** (em alguns aparelhos fica em *Gerenciamento geral › Idioma › Conversão de texto em voz*).
2. Escolha **Phonon PT** como mecanismo preferencial.
3. Toque na **engrenagem** ao lado de "Phonon PT" para abrir as configurações.

## O que tem nas configurações

| Grupo | Opções |
|---|---|
| Voz | Escolher, importar (.safetensors) e remover vozes; testar a voz |
| Velocidade, tom e volume | Cada um tem **"O mesmo que a da fala"** (recomendado) ou uma porcentagem personalizada. Também há o **Aumento especial de velocidade**, que vai até 4×. |
| Otimização do volume | Deixa todas as vozes no mesmo volume, alto e claro como as vozes do Google. **Normal** ou **Alta** (para lugares barulhentos); um limitador evita distorção. |
| Taxa de amostragem | De **Automática** (24 kHz, a taxa em que a voz é gerada, a mais rápida) até **96 kHz**. Acima de 24 kHz o áudio é reamostrado: pode combinar melhor com alguns fones e aparelhos, mas não aumenta a qualidade da voz. |
| Mostrar ícone na tela inicial | Desmarcado por padrão. Marcado, o Phonon PT aparece na gaveta de apps e abre direto nestas configurações. |
| Utilizar um TTS alternativo | Escolha outro motor instalado (ex.: Google). Se a voz do Phonon travar, ainda estiver carregando ou falhar, a fala sai por ele, e o leitor de tela nunca fica mudo. |
| Suportar a mais recente API de TTS | Informa ao leitor de tela e aos apps o trecho que está sendo falado (Android 8+), para destacar o texto durante a leitura, e os recursos da voz. |
| Desempenho | Perfis (Máximo, Rápido, Equilibrado, Qualidade máxima, Economia, Personalizado), modo do modelo (q8/f32), processadores lógicos e prioridade |
| Anti-engasgo | Buffer antes de tocar (automático, 0 a 800 ms, frase inteira), cortar silêncio e dividir textos longos |
| Leitura do texto | Emojis (nome, só "emoji" ou ignorar), pontuação (nenhuma, alguma, maioria, toda), números (por extenso, dígitos ou deixar a voz decidir), pausas de entonação, abreviaturas e dicionário de pronúncia |
| Ferramentas | Diagnóstico, reiniciar o motor, sobre |

"O mesmo que a da fala" segue a velocidade, o tom e o volume que o leitor de tela pede, dentro de limites seguros: velocidade de 0,5× a 2,5× (ou até 4× com o aumento especial) e tom de no máximo meia oitava para cima ou para baixo. Assim, a voz não "quebra" com valores extremos.

O **dicionário de pronúncia** troca um texto por outro antes da leitura. Ele aceita palavra inteira ou parte de palavra, com ou sem diferença entre maiúsculas e minúsculas, e expressões regulares. Ele também importa e exporta arquivos JSON.

## Novidades da 2.1.2

- **Atualizações** (nas configurações): histórico de novidades de cada versão e "Verificar atualização", que abre no navegador a página cujo endereço você define. O app continua sem permissão de internet, por isso ele não baixa nada sozinho.
- **Otimização do volume > Normal 2:** limita o ganho pelos picos da voz e usa um limitador que reduz o volume todo em vez de cortar o pico, então não distorce. Fica um pouco mais baixa que a Normal 1 em vozes muito picudas.
- **Clone sua voz na Gradium:** abre o Gradium Studio (https://studio.gradium.ai/) no navegador.
- **Resposta:** mais frases comuns de leitores de tela ("Cancelar, botão", dias, meses, números até 100) prontas no cache.

## Fala sem "picotar" (versão 2.0.1)

Frases curtas e médias (até ~140 caracteres) vão inteiras para o modelo, sem pausas artificiais nas vírgulas, então a entonação fica natural. Em textos longos o app guarda um pouco mais de áudio antes de tocar, para a fala não parar e andar.

## Emojis (versão 2.0.1)

Com "Ler o nome do emoji", o app usa os nomes oficiais em português do Unicode (CLDR). O `build.bat` baixa a lista mais recente ao gerar o APK (precisa de internet nessa etapa); sem internet, usa a lista interna. Bandeiras são lidas com o nome do país ("bandeira: Brasil"), inclusive Inglaterra, Escócia e País de Gales. Tons de pele e combinações (família, profissões) também são lidos.

## Resposta rápida (versão 2.0, automática)

- **Cache de áudio que vale em qualquer velocidade:** cada fala curta gerada é guardada como sai do modelo, e a velocidade, o tom e o volume são aplicados na hora de tocar. Uma frase repetida toca em menos de 1 milissegundo, mesmo que você mude a velocidade do leitor de tela.
- **Geração antecipada:** depois que a voz carrega, o app gera uma vez as letras, números, símbolos e palavras comuns dos leitores de tela ("botão", "marcado", "toque duas vezes para ativar"...). Roda com prioridade baixa, só com a tela ligada, e para na hora quando o leitor de tela fala. O cache fica salvo, então isso só acontece uma vez por voz.
- **Falas curtas divididas nas vírgulas:** "Cancelar, botão" vira "Cancelar" + "botão". O começo sai mais rápido e as partes repetidas vêm do cache.
- **Começa a tocar no primeiro pedaço** de áudio quando o aparelho tem folga.

## Economia de energia (automática, sem configuração)

Apps de terceiros com Phonon gastam muita bateria. Este motor:

- usa só os núcleos de desempenho, no máximo 4, porque os núcleos econômicos gastam energia sem reduzir o atraso;
- guarda em cache o áudio de frases curtas repetidas ("Botão", "Toque duas vezes para ativar"), que tocam de novo sem usar o modelo;
- para a geração **no mesmo instante** em que a fala é interrompida;
- gera o texto trecho a trecho, à medida que toca, então um texto longo interrompido não é gerado inteiro;
- troca f32 por q8 automaticamente com a economia de bateria do Android ligada ou com a bateria abaixo de 20%;
- tira o modelo da memória após 5 minutos de tela desligada sem fala, e o recarrega assim que a tela liga;
- desliga o processamento de áudio quando velocidade e tom estão em 100%;
- não usa wakelock nem roda nada em segundo plano quando não está falando.

## 32 e 64 bits

- **64 bits (arm64-v8a, x86_64): suportado.** No arm64 vão duas versões da biblioteca, e o app escolhe sozinho pela CPU: uma rápida (dotprod + fp16) e uma compatível com qualquer celular.
- **32 bits (armeabi-v7a, x86): tentativa.** A Gradium não publica a biblioteca de 32 bits. O `build_native.sh` tenta compilá-la, e eu não consegui testar se compila.
  - Se der certo, funciona.
  - Se falhar, o APK continua sendo gerado e funciona normalmente em 64 bits. Num aparelho de 32 bits, o app abre e o **Diagnóstico** explica o motivo.

## Como gerar o APK (Windows)

0. Instale o **Visual Studio Build Tools** com a parte de C++ (o Rust precisa dele no Windows):
   `winget install Microsoft.VisualStudio.2022.BuildTools --override "--wait --passive --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended"`
   e reinicie o computador.
1. Instale o **Android Studio**. No *SDK Manager › SDK Tools*, marque **NDK (Side by side)** e **CMake**.
2. Instale o **Git para Windows** (https://git-scm.com) e o **Rust** (https://rustup.rs).
3. Tenha o modelo: gere antes o add-on do NVDA, com a pasta `phononPT` ao lado da pasta `PhononPT-Android`, ou tenha o add-on instalado no NVDA. O `build.bat` copia o modelo de lá.
4. Dê dois cliques em **`build.bat`**.
5. Os APKs ficam na pasta **`saida`**. Use o **universal** se não souber qual escolher, ou o `arm64-v8a`, que é menor, para a maioria dos celulares.

Se a compilação da biblioteca falhar no Windows, rode `build_native.sh` dentro do **WSL** (Ubuntu) e depois rode o `build.bat` de novo. Ele detecta que as bibliotecas já existem.

No Linux ou no macOS: `./build_native.sh`, copie o modelo para `app/src/main/assets/model/` e rode `./gradlew assembleRelease`.

## Observações técnicas

- O modelo vai dentro do APK e é copiado para a memória interna na primeira vez. Por isso a **primeira** fala pode demorar alguns segundos, e depois não demora mais. O espaço ocupado é cerca de duas vezes o tamanho do modelo.
- A API da biblioteca para Android não tem controle de velocidade. A velocidade e o tom são feitos por processamento de áudio (WSOLA), o mesmo algoritmo do add-on, portado para C.
- O modo q4k do add-on não existe no Android. Os perfis rápidos usam q8.
- Mudar o número de processadores lógicos reinicia o motor de voz. O leitor de tela pode ficar mudo por um instante.
- O token do Hugging Face **não** vai no app. Ele só é usado no seu computador para baixar o modelo.

## Licença

O modelo Phonon é da Gradium, sob **CC BY-NC 4.0**: uso não comercial e com atribuição. Veja `LICENCA_MODELO.txt`.
