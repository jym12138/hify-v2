import { ref } from 'vue'
import { defineStore } from 'pinia'

export const TOKEN_KEY = 'hify_token'
export const USERNAME_KEY = 'hify_username'

/** 用户登录态（token + 用户名本地暂存，刷新后仍可恢复） */
export const useUserStore = defineStore('user', () => {
  const token = ref<string>(localStorage.getItem(TOKEN_KEY) ?? '')
  const username = ref<string>(localStorage.getItem(USERNAME_KEY) ?? '')

  function setLogin(tokenValue: string, name: string) {
    token.value = tokenValue
    username.value = name
    localStorage.setItem(TOKEN_KEY, tokenValue)
    localStorage.setItem(USERNAME_KEY, name)
  }

  function logout() {
    token.value = ''
    username.value = ''
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USERNAME_KEY)
  }

  return { token, username, setLogin, logout }
})
