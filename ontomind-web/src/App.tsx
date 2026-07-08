import { Routes, Route, Navigate } from 'react-router-dom';
import MainLayout from './layouts/MainLayout';
import Login from './pages/Login';
import Register from './pages/Register';
import Dashboard from './pages/Dashboard';
import DataSource from './pages/DataSource';
import UnstructuredData from './pages/UnstructuredData';
import Ontology from './pages/Ontology';
import ModelManagement from './pages/ModelManagement';
import OntologyApiService from './pages/OntologyApp/OntologyApiService';
import OntologyKnowledgeService from './pages/OntologyApp/OntologyKnowledgeService';
import OntologyAgent from './pages/OntologyAgent';
import Instantiation from './pages/Instantiation';
import DataBrowser from './pages/DataBrowser';
import UserManagement from './pages/System/UserManagement';
import BackupManagement from './pages/System/Backup';
import AuthGuard from './components/AuthGuard';

function App() {
  return (
    <Routes>
      <Route path="/login" element={<Login />} />
      <Route path="/register" element={<Register />} />
      <Route
        path="/"
        element={
          <AuthGuard>
            <MainLayout />
          </AuthGuard>
        }
      >
        <Route index element={<Navigate to="/dashboard" replace />} />
        <Route path="dashboard" element={<Dashboard />} />
        <Route path="datasource" element={<DataSource />} />
        <Route path="unstructured-data" element={<UnstructuredData />} />
        <Route path="ontology" element={<Ontology />} />
        <Route path="model-management" element={<ModelManagement />} />
        <Route path="instantiation" element={<Instantiation />} />
        <Route path="instantiation/data-browser" element={<DataBrowser />} />
        <Route path="ontology-app/api-service" element={<OntologyApiService />} />
        <Route path="ontology-app/knowledge-service" element={<OntologyKnowledgeService />} />
        <Route path="ontology-agent" element={<OntologyAgent />} />
        <Route path="system/users" element={<UserManagement />} />
        <Route path="system/backup" element={<BackupManagement />} />
      </Route>
    </Routes>
  );
}

export default App;
