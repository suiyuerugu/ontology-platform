import axios from 'axios';
import { getToken, removeToken } from '@/utils/auth';
import { message } from 'antd';

const client = axios.create({
  // 生产环境使用相对路径通过nginx代理，开发环境代理到后端
  baseURL: import.meta.env.VITE_API_BASE_URL || '/ontomind/api/v1',
  timeout: 300000, // 5分钟，大文件上传需要更长超时
  headers: { 'Content-Type': 'application/json' },
  maxContentLength: Infinity,
  maxBodyLength: Infinity,
});

// 请求拦截器：注入 JWT
client.interceptors.request.use((config) => {
  const token = getToken();
  if (token) config.headers.Authorization = `Bearer ${token}`;
  // 如果请求体是 FormData，删除默认的 Content-Type，让浏览器自动设置（含 boundary）
  if (config.data instanceof FormData) {
    config.headers.delete('Content-Type');
  }
  return config;
});

// 响应拦截器：统一错误处理
client.interceptors.response.use(
  (response) => response.data,
  (error) => {
    if (error.response?.status === 401) {
      removeToken();
      window.location.href = '/ontomind/login';
      message.error('登录已过期，请重新登录');
      return Promise.reject(error);
    }

    // 提取错误消息
    let errorMessage = '请求失败';
    const backendError = error.response?.data;

    if (backendError) {
      // 优先使用后端返回的 message 字段
      if (backendError.message) {
        errorMessage = backendError.message;
      } else if (backendError.detail) {
        // 兼容 FastAPI 等返回的 detail 字段
        errorMessage = backendError.detail;
      } else if (typeof backendError === 'string') {
        errorMessage = backendError;
      }
    } else if (error.message) {
      errorMessage = error.message;
    }

    // 网络错误特殊处理
    if (!error.response) {
      errorMessage = '网络连接失败，请检查网络设置';
    }

    message.error(errorMessage);
    return Promise.reject(error);
  }
);

export default client;
