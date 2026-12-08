# 🥝 KiwiList

Lista de tarefas para Android com widget na tela inicial e sincronização opcional com o PC.

## Funcionalidades

- **Ordem por arrastar**: a prioridade é a posição na lista; segure e arraste para reordenar.
- **Prazos**: data com horário opcional (sem horário, vale até o fim do dia e aparece só a data). Tarefas com prazo ficam **vermelhas** quando faltam menos de X horas (padrão 24h, ajustável no ⏰ do topo) e sobem para o início da lista.
- **Tarefas recorrentes**: diária, semanal, quinzenal, mensal ou anual. Ao concluir, a tarefa pula para a próxima data e só reaparece na lista N dias antes (padrão 7).
- **Aparecer perto do prazo**: qualquer tarefa com prazo pode ficar escondida em *Em espera* até
  N dias antes (no diálogo: *Aparecer na lista → Perto do prazo*). Nas não recorrentes o padrão é
  *Sempre*, então as tarefas que já existiam continuam aparecendo.
- **Tarefas condicionais**: uma tarefa pode depender de outra e só aparece depois que a outra for concluída.
- **Categorias**: cada tarefa pode ter uma categoria, cada uma com sua cor (botão *Categorias*).
  Além da visão **Todas**, há a visão **Por categoria**: as vermelhas ficam numa seção
  *Urgentes* no topo e as demais em blocos por categoria (na ordem que você escolher), mantendo
  a ordem relativa da lista. Arrastar dentro de um bloco também muda a ordem na visão *Todas*.
  Recorrentes e condicionais mantêm a categoria. Excluir uma categoria não apaga as tarefas: elas
  vão para *Sem categoria*.
- **Widget**: mostra as tarefas pendentes e permite concluí-las direto da tela inicial. O botão
  no topo do widget alterna entre *Todas* e *Categorias*.
- **Sincronização com o PC** (opcional): veja e edite as tarefas no navegador, sem login, via Firebase Firestore (plano gratuito).
- **Página do PC também sem Firebase**: dá para usar a página como lista independente, salva no navegador.

## Estrutura

```
app/                          App Android (Kotlin + Jetpack Compose + Glance)
  src/main/java/com/kiwilist/
    data/                     Tarefas, regras de prazo/recorrência, armazenamento e sincronização
    ui/                       Telas e diálogos
    widget/                   Widget da tela inicial
pc/KiwiList.html              Página para usar no PC (abre direto do disco, sem servidor)
firestore.rules               Regras de segurança do Firestore
```

## Arquivos que ficam FORA do git

Alguns arquivos têm dados sensíveis ou específicos de cada pessoa e estão no `.gitignore`.
Quem clonar o projeto precisa criá-los a partir dos modelos:

| Arquivo (ignorado) | Modelo | Para que serve | Obrigatório? |
|---|---|---|---|
| `firebase.properties` | `firebase.properties.example` | Projeto Firebase usado pelo app | Não: sem ele o app funciona, só sem sincronização |
| `pc/firebase-config.js` | `pc/firebase-config.example.js` | Projeto Firebase usado pela página do PC aberta do disco | Não: sem ele a página pede a configuração na primeira vez |
| `keystore.properties` + `*.jks` | — (veja abaixo) | Chave que assina o APK de release | Só para gerar o APK de release |
| `local.properties` | — (criado pelo Android Studio) | Caminho do Android SDK | Automático |

> ⚠️ **Guarde uma cópia da chave `.jks` e da senha em lugar seguro.** Ela não vai para o
> GitHub. Sem ela não é possível gerar atualizações que o Android aceite instalar por cima
> do app já instalado (seria preciso desinstalar e perder os dados).

## Como compilar

1. Instale o [Android Studio](https://developer.android.com/studio) e abra esta pasta.
2. (Opcional) Configure a sincronização — veja abaixo.
3. Para testar: botão ▶ Run no Android Studio (gera a versão debug, sem precisar de chave).
4. Para gerar o APK de release assinado:
   - Crie uma chave: no Android Studio, *Build → Generate Signed App Bundle or APK → APK → Create new...*
   - Crie `keystore.properties` na raiz:
     ```properties
     storeFile=kiwilist-release.jks
     storePassword=SUA_SENHA
     keyAlias=kiwilist
     keyPassword=SUA_SENHA
     ```
   - Rode `.\gradlew.bat assembleRelease`. O APK sai em `app/build/outputs/apk/release/`.

## Configurar a sincronização com o PC

1. Em [console.firebase.google.com](https://console.firebase.google.com), crie um projeto (o Google Analytics pode ficar desativado).
2. *Criação → Firestore Database → Criar banco de dados* (edição Standard, modo produção, qualquer local).
3. Na aba **Regras** do Firestore, cole o conteúdo de [`firestore.rules`](firestore.rules) e publique.
4. *Configurações do projeto → Seus apps → Web `</>`*: registre um app e copie `apiKey`, `projectId` e `appId`.
5. Preencha esses três valores em `firebase.properties` (copie de `firebase.properties.example`).
   Guarde também o bloco `firebaseConfig` num lugar seu (uma nota, por exemplo): a página do PC
   vai pedi-lo uma vez em cada navegador.
6. Compile e instale o app.

### Usar

- **No celular**: toque na nuvem ☁️ no topo → *Ligar sincronização*. Aparece um código secreto de 24 caracteres.
- **No PC**: abra a página (veja abaixo). Na primeira vez em cada navegador ela pede:
  1. a configuração do Firebase — cole o bloco `firebaseConfig`;
  2. o código do celular.

  Os dois ficam salvos só naquele navegador. Para trocar: links *trocar código* e
  *trocar configuração do Firebase* na própria página.
- **Usar no PC sem Firebase**: na primeira tela da página, clique em **Usar sem sincronizar**.
  As tarefas ficam salvas só naquele navegador (aviso "💾 salvo só neste navegador" no topo).
  ⚠️ Limpar os dados de navegação apaga a lista, e cada navegador tem a sua.
  Para sincronizar depois: link **ligar sincronização** → cole a configuração do Firebase →
  **Criar nova lista** — as tarefas do navegador vão para a nuvem junto.
- **Começar pelo PC** (sem celular): na tela do código, clique em **Criar nova lista**. A página
  mostra o código (também disponível depois em *ver código*). Para usar no celular:
  *☁️ → Já tenho um código*.
  Se você já tem tarefas no celular, comece **pelo celular**: ao conectar a uma lista criada no PC,
  as tarefas do celular são substituídas pelas da lista.
- **Celular novo**: *☁️ → Já tenho um código*. As tarefas do aparelho são substituídas pelas da nuvem.

### Onde abrir a página do PC

- **GitHub Pages** (recomendado): em *Settings → Pages* do repositório, escolha
  *Deploy from a branch*, branch `main`, pasta `/ (root)`. A página fica em
  `https://SEU-USUARIO.github.io/KiwiList/pc/KiwiList.html` e abre em qualquer computador.
  O site publicado **não contém nenhuma chave**: a configuração é colada por você no navegador.
- **Direto do disco**: clique duplo em `pc/KiwiList.html`. Se existir um `pc/firebase-config.js`
  (copiado de `pc/firebase-config.example.js` e preenchido) na mesma pasta, a página usa ele e
  não pede a configuração.

## Segurança

- **Não há login**: o código secreto é o "endereço" da sua lista. Quem tem o código vê e edita
  as tarefas; quem não tem não consegue lê-las nem descobrir que existem — as regras do
  Firestore não permitem listar os códigos. Não compartilhe o código.
- **A configuração do Firebase não é uma senha**: ela só identifica o projeto e vai dentro do
  APK. Ela fica fora do git e do site por cuidado, mas quem a tiver só consegue criar listas
  novas (gastando a cota gratuita), nunca ler as suas. No plano gratuito (Spark) não há
  cobrança: se a cota acabar, a sincronização para até o dia seguinte.
- **O que realmente precisa de sigilo**: a chave de assinatura (`.jks` + `keystore.properties`)
  e o seu código de sincronização.

## Funcionamento offline

O app guarda tudo no próprio celular e funciona sem internet; as alterações são enviadas
quando a conexão volta. Com o app fechado, ele busca mudanças feitas no PC a cada ~30 minutos
(para manter o widget atualizado).

## Compatibilidade entre versões

Atualizar o app por cima mantém todas as tarefas. As categorias ficam no mesmo documento da
lista no Firestore, então **as regras do Firestore não precisam mudar**. Use a mesma versão no
celular e na página do PC: uma versão antiga que editar uma tarefa pode apagar a categoria dela.
