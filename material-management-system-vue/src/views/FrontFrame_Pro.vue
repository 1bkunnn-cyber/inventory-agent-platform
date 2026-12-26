<template>
  <div class="front-container-pro">
    <TopBar />
    
    <div class="main-content">
      <MenuLine />
      
      <!-- Hero Section -->
      <div class="hero-section">
        <div class="hero-content">
          <div class="hero-text">
            <h1>{{ projectStore.getProjectName }}</h1>
            <p>库存动态 · 领用审批 · 智能查询</p>
            <nav class="quick-links" aria-label="业务快捷入口">
              <router-link to="/dashboard">进入工作台</router-link>
              <router-link to="/application-manage">领用申请</router-link>
              <router-link to="/assistant">物资助手</router-link>
            </nav>
          </div>
          <!-- Hero Carousel (Smaller, Card-like) -->
          <div class="hero-carousel-wrapper">
            <el-carousel height="280px" direction="vertical" :autoplay="true">
              <el-carousel-item v-for="(item, index) in carouselImages" :key="index">
                 <button
                   type="button"
                   class="carousel-card"
                   :disabled="!item.id"
                   @click="item.id ? $router.push(`/news/${item.id}`) : null"
                 >
                    <img :src="item.url" class="carousel-img" :alt="item.title || '新闻封面'" @error="handleImageError" />
                    <div class="carousel-overlay" v-if="item.title">
                      <span>{{ item.title }}</span>
                    </div>
                 </button>
              </el-carousel-item>
            </el-carousel>
          </div>
        </div>
      </div>

      <div class="dashboard-grid">
        <!-- News Column -->
        <div class="news-column">
          <div class="section-header">
            <h3><el-icon><Reading /></el-icon> 最新动态</h3>
            <el-button text bg size="small" @click="$router.push('/news')">查看全部</el-button>
          </div>
          
          <div class="news-grid">
            <button
              type="button"
              v-for="news in newsList" 
              :key="news.id" 
              class="news-item"
              @click="$router.push(`/news/${news.id}`)"
            >
              <div class="news-thumb">
                <img :src="news.coverUrl || defaultImage" :alt="news.title || '新闻封面'" @error="handleImageError" />
              </div>
              <div class="news-info">
                <h4>{{ news.title }}</h4>
                <span class="news-date">{{news.createTime?.slice(0,10)}}</span>
              </div>
            </button>
          </div>
        </div>

        <!-- Announcement Column -->
        <div class="announcement-column">
          <div class="section-header">
            <h3><el-icon><Bell /></el-icon> 公告通知</h3>
            <el-button text bg size="small" @click="$router.push('/announcement')">更多</el-button>
          </div>
          
          <div class="announcement-list">
             <div 
               v-for="announcement in announcementList" 
               :key="announcement.id"
               class="announce-card"
             >
               <div class="announce-title">{{ announcement.title }}</div>
               <div class="announce-body">{{ announcement.content }}</div>
             </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useProjectStore } from '@/stores/project/project'
const projectStore = useProjectStore()
import { ref, computed, onMounted } from 'vue';
import { ElMessage } from 'element-plus';
import { useNewsStore } from '@/stores/news';
import { useAnnouncementStore } from '@/stores/announcement';
import { Reading, Bell } from '@element-plus/icons-vue';
import TopBar from '@/components/TopBar.vue';
import MenuLine from '@/components/MenuLine.vue';

const newsStore = useNewsStore();
const announcementStore = useAnnouncementStore();

const defaultImage = '/inventory-cover.svg';
const newsList = ref([]);
const announcementList = ref([]);

const carouselImages = computed(() => {
  const images = newsList.value.slice(0, 5).map(news => ({
    url: news.coverUrl || defaultImage,
    id: news.id,
    title: news.title
  }));
  if (!images.length) {
    images.push({ url: defaultImage, id: null, title: '暂无新闻' });
  }
  return images;
});

const handleImageError = (e: Event) => {
  const image=e.target as HTMLImageElement
  if(!image.src.endsWith(defaultImage))image.src=defaultImage;
};

onMounted(async () => {
  try {
    const newsData = await newsStore.fetchNewsList();
    newsList.value = newsData.slice(0, 6);
    const announcementData = await announcementStore.fetchAnnouncements();
    announcementList.value = announcementData.slice(0, 5);
  } catch (error: any) {
    ElMessage.error('加载数据失败: ' + error.message);
  }
});
</script>

<style scoped>
.front-container-pro {
  min-height: 100vh;
  background-color: #f8fafc; /* Slate 50 */
}

.main-content {
  padding-top: 60px;
  max-width: 1200px;
  margin: 0 auto;
  padding-bottom: 60px;
}

/* Hero Section */
.hero-section {
  background: #ffffff;
  border-radius: 12px;
  padding: 30px;
  margin: 20px;
  box-shadow: 0 1px 3px rgba(0,0,0,0.05);
  display: flex;
  align-items: center;
}

.hero-content {
  display: flex;
  width: 100%;
  gap: 40px;
  align-items: center;
}

.hero-text {
  flex: 1;
}

.hero-text h1 {
  font-size: 32px;
  color: #0f172a;
  margin: 0 0 10px 0;
  font-weight: 800;
  letter-spacing: -0.5px;
}

.hero-text p {
  color: #64748b;
  font-size: 18px;
}

.hero-carousel-wrapper {
  width: 400px;
  border-radius: 8px;
  overflow: hidden;
  box-shadow: 0 4px 6px -1px rgba(0,0,0,0.1);
}

.carousel-card {
  height: 100%;
  position: relative;
  cursor: pointer;
  border: none;
  padding: 0;
  width: 100%;
  background: transparent;
}

.carousel-card:disabled {
  cursor: default;
}

.carousel-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.carousel-overlay {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  background: linear-gradient(to top, rgba(0,0,0,0.8), transparent);
  padding: 20px 15px;
  color: white;
  font-weight: 500;
}

/* Dashboard Grid */
.dashboard-grid {
  display: grid;
  grid-template-columns: 2fr 1fr;
  gap: 24px;
  padding: 0 20px;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  padding-bottom: 8px;
  border-bottom: 1px solid #e2e8f0;
}

.section-header h3 {
  font-size: 18px;
  color: #334155;
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
}

/* News Grid */
.news-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 20px;
}

.news-item {
  background: white;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid #e2e8f0;
  transition: transform 0.2s, box-shadow 0.2s;
  cursor: pointer;
  padding: 0;
  text-align: left;
}

.news-item:hover {
  transform: translateY(-2px);
  box-shadow: 0 10px 15px -3px rgba(0,0,0,0.1);
  border-color: #cbd5e1;
}

.news-thumb {
  height: 160px;
  overflow: hidden;
}

.news-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.5s;
}

.news-item:hover .news-thumb img {
  transform: scale(1.05);
}

.news-info {
  padding: 16px;
}

.news-info h4 {
  margin: 0 0 8px 0;
  font-size: 15px;
  line-height: 1.4;
  color: #1e293b;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.news-date {
  font-size: 12px;
  color: #94a3b8;
}

/* Announcement List */
.announcement-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.announce-card {
  background: #ffffff;
  padding: 16px;
  border-radius: 8px;
  border-left: 4px solid #3b82f6;
  box-shadow: 0 1px 2px rgba(0,0,0,0.05);
}

.announce-title {
  font-weight: 600;
  color: #0f172a;
  margin-bottom: 6px;
}

.announce-body {
  font-size: 13px;
  color: #64748b;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.hero-section{background:linear-gradient(110deg,#103442,#0b5755);border-radius:18px}
.hero-text h1{color:white}
.hero-text p{color:#cee5e5}
.quick-links{display:flex;flex-wrap:wrap;gap:10px;margin-top:24px}
.quick-links a{border:1px solid #91bcba;color:white;text-decoration:none;border-radius:8px;padding:10px 14px;font-size:14px}
.quick-links a:first-child,.quick-links a:hover{color:#104742;background:#a3f5d9}
@media(max-width:850px){
  .hero-content{flex-direction:column;gap:12px}
  .hero-section{padding:18px;margin:12px}
  .hero-carousel-wrapper{width:100%;min-width:0}
  .dashboard-grid{display:block;padding:12px}
  .announcement-column{margin-top:18px}
}
</style>
