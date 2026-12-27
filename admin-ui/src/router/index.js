import { createWebHistory, createRouter } from 'vue-router'
import Layout from '@/layout'
export const constantRoutes = [
 {path:'/brand-ip-nest',component:Layout,hidden:true,children:[
  {path:'sop',name:'NestSop',component:()=>import('@/views/operations/nest/NestSop.vue'),meta:{title:'小窝互动视频 SOP',activeMenu:'/brand-ips/list'}},
  {path:':id/overview',name:'BrandOverview',component:()=>import('@/views/operations/brandIps.vue'),meta:{title:'IP 概览',activeMenu:'/brand-ips/list'}},
  {path:':id/room',name:'BrandBackground',component:()=>import('@/views/operations/brandIps.vue'),meta:{title:'正式空窝背景',activeMenu:'/brand-ips/list'}},
  {path:':id',name:'NestInteractions',component:()=>import('@/views/operations/nest/Interactions.vue'),meta:{title:'小窝配置',activeMenu:'/brand-ips/list'}},
  {path:':id/backgrounds',name:'NestBackgrounds',component:()=>import('@/views/operations/nest/BackgroundCandidates.vue'),meta:{title:'候选背景',activeMenu:'/brand-ips/list'}}
 ]},
 {path:'/system/dict-data',component:Layout,hidden:true,children:[
  {path:'index/:dictId(\\d+)',name:'Data',component:()=>import('@/views/system/dict/data.vue'),meta:{title:'字典数据',activeMenu:'/system/dict'}}
 ]},
 {path:'/login',component:()=>import('@/views/login.vue'),hidden:true},
 {path:'/',redirect:'/brand-ips/list',hidden:true},
 {path:'/index',redirect:'/brand-ips/list',hidden:true},
 {path:'/user',component:Layout,hidden:true,children:[{path:'profile/:activeTab?',name:'Profile',component:()=>import('@/views/operations/account.vue'),meta:{title:'账号与权限'}}]},
 {path:'/401',component:()=>import('@/views/error/401.vue'),hidden:true},
 {path:'/:pathMatch(.*)*',component:()=>import('@/views/error/404.vue'),hidden:true}
]
export const dynamicRoutes=[]
export default createRouter({history:createWebHistory('/admin/'),routes:constantRoutes,scrollBehavior:()=>({top:0})})
