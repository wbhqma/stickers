// The visitor's clock determines the scene. Only load the banner in use.
const scenes = [
  [0,  '00-sleep',     'Zzz…　晚安，好梦'],
  [6,  '06-breakfast', '早安呀～　要来一口吗'],
  [8,  '08-sakura',    '上午好呀！　今天贴什么'],
  [12, '12-nap',       '嘘…午睡中　正在充电喵'],
  [14, '14-aquarium',  '下午好呀～　快看！小水母'],
  [18, '18-sunset',    '今天辛苦啦　陪我看晚霞'],
  [20, '20-mask',      '哈～欠…　你也早点睡']
]

const hero = document.getElementById('hero')
let sceneTimer

function syncScene() {
  const now = new Date()
  const [, file, alt] = scenes.findLast(([hour]) => hour <= now.getHours())
  if (hero.dataset.scene !== file) {
    hero.dataset.scene = file
    hero.alt = alt
    hero.src = '/scenes/' + file + '.webp'
  }
  clearTimeout(sceneTimer)
  // Recheck on the next minute, including after time zone changes.
  sceneTimer = setTimeout(syncScene, 60000 - now.getTime() % 60000)
}

window.addEventListener('pageshow', syncScene)
document.addEventListener('visibilitychange', syncScene)
syncScene()
